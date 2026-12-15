package com.fongmi.android.tv.player.exo;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.media3.common.C;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.common.audio.TimedPcmBuffer;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.player.audio.AudioTranslationService;
import com.fongmi.android.tv.player.audio.RealtimeAudioTranslation;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.protobuf.CodedInputStream;
import com.google.protobuf.CodedOutputStream;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLog;
import org.robolectric.shadows.ShadowSystemClock;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.Base64;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import okio.ByteString;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, manifest = Config.NONE, sdk = 35)
public final class RealtimeAudioTranslationTest {

    @Test
    public void waitsForSessionAndPlaybackBeforeSendingPcmAndConvertsTranscript() throws Exception {
        LinkedBlockingQueue<JsonObject> messages = new LinkedBlockingQueue<>();
        LinkedBlockingQueue<WebSocket> sockets = new LinkedBlockingQueue<>();
        try (MockWebServer server = new MockWebServer()) {
            server.enqueue(new MockResponse().withWebSocketUpgrade(new WebSocketListener() {
                @Override
                public void onOpen(@NonNull WebSocket socket, @NonNull Response response) {
                    sockets.add(socket);
                }

                @Override
                public void onClosing(@NonNull WebSocket socket, int code, @NonNull String reason) {
                    socket.close(code, null);
                }

                @Override
                public void onMessage(@NonNull WebSocket socket, @NonNull String text) {
                    messages.add(JsonParser.parseString(text).getAsJsonObject());
                }
            }));
            AudioProcessor.AudioFormat format = new AudioProcessor.AudioFormat(24_000, 1, C.ENCODING_PCM_16BIT);
            TimedPcmBuffer audio = new TimedPcmBuffer(new Object());
            audio.offer(ByteBuffer.wrap(new byte[960]), 0, format, 200_000);
            OkHttpClient transport = new OkHttpClient();
            RealtimeAudioTranslation session = new RealtimeAudioTranslation((request, listener) -> transport.newWebSocket(request.newBuilder().url(server.url(request.url().encodedPath() + "?" + request.url().encodedQuery())).build(), listener), new AudioTranslationService.Selection(AudioTranslationService.OPENAI, "fixture-key", "").withTargetLanguage("zh-TW"), audio, format);
            try {
                RecordedRequest request = server.takeRequest(3, TimeUnit.SECONDS);
                assertNotNull(request);
                assertEquals("/v1/realtime/translations?model=gpt-realtime-translate", request.getPath());
                assertEquals("Bearer fixture-key", request.getHeader("Authorization"));
                WebSocket socket = sockets.poll(3, TimeUnit.SECONDS);
                assertNotNull(socket);
                JsonObject update = awaitEvent(messages, "session.update");
                assertEquals("zh", update.getAsJsonObject("session").getAsJsonObject("audio").getAsJsonObject("output").get("language").getAsString());

                session.setPlaybackPositionUs(220_000);
                assertNull(messages.poll(150, TimeUnit.MILLISECONDS));
                session.setPlaybackPositionUs(210_000);
                socket.send("{\"type\":\"session.updated\"}");
                assertNull(messages.poll(150, TimeUnit.MILLISECONDS));
                session.setPlaybackPositionUs(220_000);

                JsonObject append = awaitEvent(messages, "session.input_audio_buffer.append");
                assertEquals(960, Base64.getDecoder().decode(append.get("audio").getAsString()).length);
                socket.send("{\"type\":\"session.input_transcript.delta\",\"delta\":\"Source text\"}");
                socket.send("{\"type\":\"session.output_transcript.delta\",\"delta\":\"欢迎使用互联网。\"}");

                awaitCaption(session, "歡迎使用互聯網。");

                audio.offerTimed(ByteBuffer.wrap(new byte[480]), format, 220_000, 230_000);
                assertNull(messages.poll(150, TimeUnit.MILLISECONDS));
                session.finish(230_000);
                awaitEvent(messages, "session.input_audio_buffer.append");
                awaitEvent(messages, "session.close");
                socket.send("{\"type\":\"session.output_transcript.delta\",\"delta\":\"最後一句\"}");
                socket.send("{\"type\":\"session.closed\"}");
                awaitFinished(session);
                assertEquals("歡迎使用互聯網。", session.getSubtitle());
                awaitCaption(session, "最後一句");
                assertNull(messages.poll(150, TimeUnit.MILLISECONDS));
            } finally {
                session.close();
            }
        }
    }
    @Test
    public void doubaoWaitsForReadyAndSendsEightyMillisecondsThenReplacesPartialWithFinal() throws Exception {
        ShadowLog.clear();
        LinkedBlockingQueue<ByteString> messages = new LinkedBlockingQueue<>();
        LinkedBlockingQueue<WebSocket> sockets = new LinkedBlockingQueue<>();
        try (MockWebServer server = new MockWebServer()) {
            server.enqueue(new MockResponse().withWebSocketUpgrade(new WebSocketListener() {
                @Override
                public void onOpen(@NonNull WebSocket websocket, @NonNull Response response) {
                    sockets.add(websocket);
                }

                @Override
                public void onClosing(@NonNull WebSocket socket, int code, @NonNull String reason) {
                    socket.close(code, null);
                }

                @Override
                public void onMessage(@NonNull WebSocket websocket, @NonNull ByteString bytes) {
                    messages.add(bytes);
                }
            }));
            AudioProcessor.AudioFormat format = new AudioProcessor.AudioFormat(16_000, 1, C.ENCODING_PCM_16BIT);
            TimedPcmBuffer audio = new TimedPcmBuffer(new Object());
            byte[] pcm = new byte[2560];
            for (int i = 0; i < pcm.length; i++) pcm[i] = (byte) i;
            audio.offer(ByteBuffer.wrap(pcm), 0, format, 0);
            OkHttpClient transport = new OkHttpClient();
            RealtimeAudioTranslation session = new RealtimeAudioTranslation(
                    (request, listener) -> transport.newWebSocket(request.newBuilder().url(server.url(request.url().encodedPath())).build(), listener),
                    new AudioTranslationService.Selection(AudioTranslationService.DOUBAO, "scope-fixture-voice-key", "ja").withTargetLanguage("zh-TW"), audio, format);
            try {
                RecordedRequest request = server.takeRequest(3, TimeUnit.SECONDS);
                assertNotNull(request);
                assertEquals("/api/v4/ast/v2/translate", request.getPath());
                assertEquals("scope-fixture-voice-key", request.getHeader("X-Api-Key"));
                assertEquals("volc.service_type.10053", request.getHeader("X-Api-Resource-Id"));
                WebSocket socket = sockets.poll(3, TimeUnit.SECONDS);
                assertNotNull(socket);
                DoubaoPacket start = readPacket(messages.poll(3, TimeUnit.SECONDS));
                assertEquals(100, start.event());
                CodedInputStream params = CodedInputStream.newInstance(start.parameters());
                assertEquals(10, params.readTag());
                assertEquals("s2t", params.readString());
                assertEquals(18, params.readTag());
                assertEquals("ja", params.readString());
                assertEquals(26, params.readTag());
                assertEquals("zh", params.readString());

                session.setPlaybackPositionUs(40_000);
                assertNull(messages.poll(150, TimeUnit.MILLISECONDS));
                socket.send(doubaoEvent(150, ""));
                DoubaoPacket chunk = readPacket(messages.poll(3, TimeUnit.SECONDS));
                assertEquals(200, chunk.event());
                CodedInputStream audioPayload = CodedInputStream.newInstance(chunk.audio());
                assertEquals(114, audioPayload.readTag());
                assertArrayEquals(pcm, audioPayload.readByteArray());

                socket.send(doubaoEvent(651, "Source text"));
                socket.send(doubaoEvent(653, ""));
                socket.send(doubaoEvent(655, "欢迎使用互联网。", 60));
                awaitLog("sourceLagMs=-20");
                assertEquals("", session.getSubtitle());
                session.setPlaybackPositionUs(60_000);
                awaitCaption(session, "歡迎使用互聯網。");
                ShadowSystemClock.advanceBy(Duration.ofMillis(1_500));
                session.setPlaybackPositionUs(80_000);
                socket.send(doubaoEvent(653, ""));
                socket.send(doubaoEvent(654, "请继续"));
                awaitCaption(session, "請繼續");

                byte[] partial = new byte[1280];
                partial[0] = 4;
                audio.offerTimed(ByteBuffer.wrap(partial), format, 80_000, 120_000);
                session.finish(120_000);
                DoubaoPacket tail = readPacket(messages.poll(3, TimeUnit.SECONDS));
                assertEquals(200, tail.event());
                CodedInputStream tailSamples = CodedInputStream.newInstance(tail.audio());
                assertEquals(114, tailSamples.readTag());
                assertArrayEquals(java.util.Arrays.copyOf(partial, 2560), tailSamples.readByteArray());
                DoubaoPacket end = readPacket(messages.poll(3, TimeUnit.SECONDS));
                assertEquals(102, end.event());
                assertNull(end.audio());
                socket.send(doubaoEvent(655, "最后一句"));
                socket.send(doubaoEvent(152, ""));
                awaitFinished(session);
                assertEquals("最後一句", session.getSubtitle());
            } finally {
                session.close();
            }
        }
    }

    @Test
    public void geminiReconnectsAfterGoAwayAndKeepsTheNewConnectionActive() throws Exception {
        var first = mock(WebSocket.class);
        var second = mock(WebSocket.class);
        var sent = new LinkedBlockingQueue<String>();
        when(second.send(anyString())).thenAnswer(call -> sent.add(call.getArgument(0)));
        var listeners = new LinkedBlockingQueue<WebSocketListener>();
        var opened = new java.util.concurrent.atomic.AtomicInteger();
        var session = new RealtimeAudioTranslation((request, listener) -> {
            listeners.add(listener);
            return opened.getAndIncrement() == 0 ? first : second;
        }, new AudioTranslationService.Selection(AudioTranslationService.GEMINI, "fixture", ""),
                new TimedPcmBuffer(new Object()), new AudioProcessor.AudioFormat(16_000, 1, C.ENCODING_PCM_16BIT));
        try {
            var original = listeners.poll(3, TimeUnit.SECONDS);
            assertNotNull(original);
            original.onMessage(first, "{\"setupComplete\":{}}");
            original.onMessage(first, "{\"sessionResumptionUpdate\":{\"resumable\":true,\"newHandle\":\"same-session\"}}");
            original.onMessage(first, "{\"goAway\":{\"timeLeft\":\"60s\"}}");
            var replacement = listeners.poll(3, TimeUnit.SECONDS);
            assertNotNull(replacement);
            original.onFailure(first, new IOException("old connection closed"), null);
            replacement.onOpen(second, mock(Response.class));
            String setup = sent.poll(3, TimeUnit.SECONDS);
            assertNotNull(setup);
            assertTrue(setup.contains("same-session"));
            replacement.onMessage(second, "{\"setupComplete\":{}}");
            session.setPlaybackPositionUs(500_000);
            original.onMessage(first, "{\"serverContent\":{\"outputTranscription\":{\"text\":\"舊字幕\"}}}");
            replacement.onMessage(second, "{\"serverContent\":{\"outputTranscription\":{\"text\":\"新的字幕\"}}}");
            awaitCaption(session, "新的字幕");
            session.finish(500_000);
            assertEquals("{\"realtimeInput\":{\"audioStreamEnd\":true}}", sent.poll(3, TimeUnit.SECONDS));
            assertEquals(0, session.getError());
        } finally {
            session.close();
        }
    }

    @Test
    public void geminiWaitsForASafeCheckpointAndKeepsReadingFromTheOldConnection() throws Exception {
        var first = mock(WebSocket.class);
        var second = mock(WebSocket.class);
        var sent = new LinkedBlockingQueue<String>();
        var oldSent = new LinkedBlockingQueue<String>();
        when(first.send(anyString())).thenAnswer(call -> oldSent.add(call.getArgument(0)));
        when(second.send(anyString())).thenAnswer(call -> sent.add(call.getArgument(0)));
        var listeners = new LinkedBlockingQueue<WebSocketListener>();
        var opened = new java.util.concurrent.atomic.AtomicInteger();
        var pcm = new TimedPcmBuffer(new Object());
        var format = new AudioProcessor.AudioFormat(16_000, 1, C.ENCODING_PCM_16BIT);
        var session = new RealtimeAudioTranslation((request, listener) -> {
            listeners.add(listener);
            return opened.getAndIncrement() == 0 ? first : second;
        }, new AudioTranslationService.Selection(AudioTranslationService.GEMINI, "fixture", ""),
                pcm, format);
        try {
            var original = listeners.poll(3, TimeUnit.SECONDS);
            assertNotNull(original);
            original.onMessage(first, "{\"setupComplete\":{}}");
            original.onMessage(first, "{\"sessionResumptionUpdate\":{\"resumable\":true,\"newHandle\":\"stale\"}}");
            original.onMessage(first, "{\"sessionResumptionUpdate\":{\"resumable\":false}}");
            original.onMessage(first, "{\"goAway\":{\"timeLeft\":\"10s\"}}");
            assertNull(listeners.poll(150, TimeUnit.MILLISECONDS));
            session.setPlaybackPositionUs(500_000);
            pcm.offer(ByteBuffer.wrap(new byte[3200]), 0, format, 200_000);
            String oldAudio = oldSent.poll(3, TimeUnit.SECONDS);
            assertNotNull(oldAudio);
            assertTrue(oldAudio.contains("realtimeInput"));
            original.onMessage(first, "{\"serverContent\":{\"outputTranscription\":{\"text\":\"before handoff.\"}}}");
            awaitCaption(session, "before handoff.");
            original.onMessage(first, "{\"sessionResumptionUpdate\":{\"resumable\":true,\"newHandle\":\"fresh\"}}");
            var replacement = listeners.poll(3, TimeUnit.SECONDS);
            assertNotNull(replacement);
            replacement.onOpen(second, mock(Response.class));
            String setup = sent.poll(3, TimeUnit.SECONDS);
            assertNotNull(setup);
            assertTrue(setup.contains("fresh"));
            assertFalse(setup.contains("stale"));
            assertEquals(0, session.getError());
        } finally {
            session.close();
        }
    }

    @Test
    public void geminiFailsAtTheDeadlineWithoutStartingFromAnUnsafeCheckpoint() throws Exception {
        var socket = mock(WebSocket.class);
        var listeners = new LinkedBlockingQueue<WebSocketListener>();
        var session = new RealtimeAudioTranslation((request, listener) -> {
            listeners.add(listener);
            return socket;
        }, new AudioTranslationService.Selection(AudioTranslationService.GEMINI, "fixture", ""),
                new TimedPcmBuffer(new Object()), new AudioProcessor.AudioFormat(16_000, 1, C.ENCODING_PCM_16BIT));
        try {
            var original = listeners.poll(3, TimeUnit.SECONDS);
            assertNotNull(original);
            original.onMessage(socket, "{\"setupComplete\":{}}");
            original.onMessage(socket, "{\"sessionResumptionUpdate\":{\"resumable\":false}}");
            original.onMessage(socket, "{\"goAway\":{\"timeLeft\":\"0.050s\"}}");
            assertNull(listeners.poll(400, TimeUnit.MILLISECONDS));
            assertEquals(R.string.audio_translation_failed, session.getError());
        } finally {
            session.close();
        }
    }

    @Test
    public void geminiReportsFailureIfTheReplacementSocketCannotOpen() throws Exception {
        var socket = mock(WebSocket.class);
        var listeners = new LinkedBlockingQueue<WebSocketListener>();
        var opened = new java.util.concurrent.atomic.AtomicInteger();
        var session = new RealtimeAudioTranslation((request, listener) -> {
            if (opened.getAndIncrement() != 0) throw new IllegalStateException("replacement socket");
            listeners.add(listener);
            return socket;
        }, new AudioTranslationService.Selection(AudioTranslationService.GEMINI, "fixture", ""),
                new TimedPcmBuffer(new Object()), new AudioProcessor.AudioFormat(16_000, 1, C.ENCODING_PCM_16BIT));
        try {
            var original = listeners.poll(3, TimeUnit.SECONDS);
            assertNotNull(original);
            original.onMessage(socket, "{\"setupComplete\":{}}");
            original.onMessage(socket, "{\"sessionResumptionUpdate\":{\"resumable\":true,\"newHandle\":\"checkpoint\"}}");
            original.onMessage(socket, "{\"goAway\":{\"timeLeft\":\"10s\"}}");
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
            while (session.getError() == 0 && System.nanoTime() < deadline) Thread.sleep(10);
            assertEquals(R.string.audio_translation_failed, session.getError());
            assertEquals(2, opened.get());
        } finally {
            session.close();
        }
    }

    @Test
    public void streamClockSeparatesPhrasesWhenDeltasArriveTogether() throws Exception {
        WebSocket socket = mock(WebSocket.class);
        var listeners = new LinkedBlockingQueue<WebSocketListener>();
        AudioProcessor.AudioFormat format = new AudioProcessor.AudioFormat(24_000, 1, C.ENCODING_PCM_16BIT);
        RealtimeAudioTranslation session = new RealtimeAudioTranslation((request, listener) -> {
            listeners.add(listener);
            return socket;
        },
                new AudioTranslationService.Selection(AudioTranslationService.OPENAI, "fixture-key", ""),
                new TimedPcmBuffer(new Object()), format);
        try {
            var listener = listeners.poll(3, TimeUnit.SECONDS);
            assertNotNull(listener);
            session.setPlaybackPositionUs(500_000);
            listener.onMessage(socket, "{\"type\":\"session.output_transcript.delta\",\"elapsed_ms\":0,\"delta\":\"早\"}");
            listener.onMessage(socket, "{\"type\":\"session.output_transcript.delta\",\"elapsed_ms\":0,\"delta\":\"安\"}");
            assertEquals("", session.getSubtitle());
            listener.onMessage(socket, "{\"type\":\"session.output_transcript.delta\",\"elapsed_ms\":3600,\"delta\":\"新句子\"}");
            assertEquals("早安", session.getSubtitle());
            ShadowSystemClock.advanceBy(Duration.ofMillis(1_499));
            assertEquals("早安", session.getSubtitle());
            ShadowSystemClock.advanceBy(Duration.ofMillis(1));
            assertEquals("新句子", session.getSubtitle());
        } finally {
            session.close();
        }
    }

    @Test
    public void waitsForPlaybackBeforeSendingDecodedAudio() throws Exception {
        WebSocket socket = mock(WebSocket.class);
        var listeners = new LinkedBlockingQueue<WebSocketListener>();
        LinkedBlockingQueue<JsonObject> frames = new LinkedBlockingQueue<>();
        when(socket.send(anyString())).thenAnswer(call -> {
            JsonObject event = JsonParser.parseString(call.getArgument(0, String.class)).getAsJsonObject();
            frames.add(event);
            return true;
        });
        AudioProcessor.AudioFormat format = new AudioProcessor.AudioFormat(24_000, 1, C.ENCODING_PCM_16BIT);
        TimedPcmBuffer queue = new TimedPcmBuffer(new Object());
        byte[] audible = new byte[1_920];
        audible[1] = 4;
        queue.offerTimed(ByteBuffer.wrap(new byte[1_920]), format, 1_160_000, 1_200_000);
        queue.offerTimed(ByteBuffer.wrap(audible), format, 1_200_000, 1_240_000);
        RealtimeAudioTranslation session = new RealtimeAudioTranslation((request, listener) -> {
            listeners.add(listener);
            return socket;
        },
                new AudioTranslationService.Selection(AudioTranslationService.OPENAI, "fixture-key", ""), queue, format);
        try {
            var listener = listeners.poll(3, TimeUnit.SECONDS);
            assertNotNull(listener);
            session.setPlaybackPositionUs(1_199_999);
            listener.onMessage(socket, "{\"type\":\"session.updated\"}");
            assertNull(frames.poll(150, TimeUnit.MILLISECONDS));

            session.setPlaybackPositionUs(1_200_000);
            assertArrayEquals(new byte[1_920], openAiPcm(frames.poll(3, TimeUnit.SECONDS)));
            assertNull(frames.poll(150, TimeUnit.MILLISECONDS));
            session.setPlaybackPositionUs(1_239_999);
            assertNull(frames.poll(150, TimeUnit.MILLISECONDS));

            session.setPlaybackPositionUs(1_240_000);
            assertArrayEquals(audible, openAiPcm(frames.poll(3, TimeUnit.SECONDS)));
            session.setPlaybackPositionUs(1_280_000);
            queue.offerTimed(ByteBuffer.wrap(new byte[1_920]), format, 1_240_000, 1_280_000);
            assertArrayEquals(new byte[1_920], openAiPcm(frames.poll(3, TimeUnit.SECONDS)));
        } finally {
            session.close();
        }
    }

    private static byte[] openAiPcm(JsonObject event) {
        assertNotNull(event);
        return Base64.getDecoder().decode(event.get("audio").getAsString());
    }

    @Test
    public void failedHandshakeLogsProviderAndStatusWithoutRequestOrResponseContent() throws Exception {
        ShadowLog.clear();
        try (MockWebServer server = new MockWebServer()) {
            server.enqueue(new MockResponse().setResponseCode(429).setBody("private-response-text"));
            AudioProcessor.AudioFormat format = new AudioProcessor.AudioFormat(16_000, 1, C.ENCODING_PCM_16BIT);
            OkHttpClient transport = new OkHttpClient();
            RealtimeAudioTranslation session = new RealtimeAudioTranslation((request, listener) ->
                    transport.newWebSocket(request.newBuilder().url(server.url("/fixture?key=secret-fixture-key")).build(), listener),
                    new AudioTranslationService.Selection(AudioTranslationService.OPENAI, "secret-fixture-key", ""),
                    new TimedPcmBuffer(new Object()), format);
            try {
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
                while (session.getError() == 0 && System.nanoTime() < deadline) Thread.sleep(10);
                assertEquals(R.string.audio_translation_limit, session.getError());
                String logs = awaitLog("stage=socket_http failure=LIMIT code=429");
                assertTrue(logs.contains("mode=audio provider=OPENAI session="));
                assertFalse(logs.contains("secret-fixture-key"));
                assertFalse(logs.contains("private-response-text"));
                assertFalse(logs.contains("/fixture"));
            } finally {
                session.close();
            }
        }
    }

    @Test
    public void missingEndAcknowledgementClosesAfterTheResponseWindow() throws Exception {
        LinkedBlockingQueue<JsonObject> events = new LinkedBlockingQueue<>();
        try (MockWebServer server = new MockWebServer()) {
            server.enqueue(new MockResponse().withWebSocketUpgrade(new WebSocketListener() {
                @Override
                public void onMessage(@NonNull WebSocket socket, @NonNull String text) {
                    JsonObject event = JsonParser.parseString(text).getAsJsonObject();
                    if ("session.update".equals(event.get("type").getAsString())) socket.send("{\"type\":\"session.updated\"}");
                    events.add(event);
                }
            }));
            AudioProcessor.AudioFormat format = new AudioProcessor.AudioFormat(48_000, 1, C.ENCODING_PCM_16BIT);
            TimedPcmBuffer audio = new TimedPcmBuffer(new Object());
            audio.offerTimed(ByteBuffer.wrap(new byte[482]), format, 0, 5_020);
            OkHttpClient transport = new OkHttpClient();
            RealtimeAudioTranslation session = new RealtimeAudioTranslation((request, listener) ->
                    transport.newWebSocket(request.newBuilder().url(server.url("/fixture")).build(), listener),
                    new AudioTranslationService.Selection(AudioTranslationService.OPENAI, "fixture", ""),
                    audio, format);
            try {
                awaitEvent(events, "session.update");
                session.setPlaybackPositionUs(5_020);
                assertAudioChunk(events, 240);
                session.finish(5_020);
                assertAudioChunk(events, 2);
                awaitEvent(events, "session.close");
                assertFalse(session.isFinished());
                ShadowSystemClock.advanceBy(Duration.ofSeconds(5));
                awaitFinished(session, 7);
                awaitLog("stage=finish_response failure=timeout");
            } finally {
                session.close();
            }
        }
    }

    private static JsonObject awaitEvent(LinkedBlockingQueue<JsonObject> events, String type) throws InterruptedException {
        JsonObject event = events.poll(3, TimeUnit.SECONDS);
        assertNotNull("Missing WebSocket event " + type, event);
        assertEquals(type, event.get("type").getAsString());
        return event;
    }

    private static void assertAudioChunk(LinkedBlockingQueue<JsonObject> events, int bytes) throws InterruptedException {
        JsonObject event = awaitEvent(events, "session.input_audio_buffer.append");
        assertEquals(bytes, Base64.getDecoder().decode(event.get("audio").getAsString()).length);
    }

    private static String awaitLog(String expected) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        String logs;
        do {
            logs = ShadowLog.getLogsForTag("SubtitleTranslation").toString();
            if (logs.contains(expected)) return logs;
            Thread.sleep(10);
        } while (System.nanoTime() < deadline);
        throw new AssertionError("Missing log entry " + expected);
    }

    private static void awaitFinished(RealtimeAudioTranslation session) throws InterruptedException {
        awaitFinished(session, 3);
    }

    private static void awaitFinished(RealtimeAudioTranslation session, int timeoutSeconds) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSeconds);
        while (!session.isFinished() && System.nanoTime() < deadline) Thread.sleep(10);
        assertTrue(session.isFinished());
        assertEquals(0, session.getError());
    }

    private record DoubaoPacket(int event, byte[] audio, byte[] parameters) {
    }

    private static DoubaoPacket readPacket(ByteString bytes) throws IOException {
        assertNotNull(bytes);
        CodedInputStream packet = CodedInputStream.newInstance(bytes.asByteBuffer());
        int event = 0;
        byte[] audio = null;
        byte[] parameters = null;
        for (int tag = packet.readTag(); tag != 0; tag = packet.readTag()) {
            switch (tag) {
                case 16 -> event = packet.readEnum();
                case 34 -> audio = packet.readByteArray();
                case 50 -> parameters = packet.readByteArray();
                default -> packet.skipField(tag);
            }
        }
        return new DoubaoPacket(event, audio, parameters);
    }

    private static ByteString doubaoEvent(int event, String text) throws IOException {
        return doubaoEvent(event, text, -1);
    }

    private static ByteString doubaoEvent(int event, String text, int endTimeMs) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        CodedOutputStream packet = CodedOutputStream.newInstance(buffer);
        packet.writeEnum(2, event);
        packet.writeString(4, text);
        if (endTimeMs >= 0) packet.writeInt32(6, endTimeMs);
        packet.flush();
        return ByteString.of(buffer.toByteArray());
    }

    private static void awaitCaption(RealtimeAudioTranslation session, String text) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        while (!text.equals(session.getSubtitle()) && System.nanoTime() < deadline) {
            Thread.sleep(10);
            ShadowSystemClock.advanceBy(Duration.ofMillis(10));
        }
        assertEquals(text, session.getSubtitle());
    }

}
