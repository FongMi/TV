package com.fongmi.android.tv.player.exo;

import androidx.media3.common.util.Util;
import androidx.media3.exoplayer.analytics.ActivePlaybackResources;
import androidx.media3.exoplayer.audio.AudioSink.AudioTrackConfig;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.Map;

final class ExoPlaybackLog {

    static JsonObject snapshot(ActivePlaybackResources resources) {
        JsonObject body = new JsonObject();
        body.add("audioDecoders", decoders(resources.getAudioDecoders()));
        body.add("videoDecoders", decoders(resources.getVideoDecoders()));
        JsonArray outputs = new JsonArray();
        resources.getAudioOutputs().forEach((config, count) -> outputs.add(describeAudioOutput(config, count)));
        body.add("audioOutputs", outputs);
        return body;
    }

    private static JsonArray decoders(Map<String, Integer> entries) {
        JsonArray result = new JsonArray();
        entries.forEach((name, count) -> result.add(describeDecoder(name, count)));
        return result;
    }

    private static JsonObject describeDecoder(String name, int instanceCount) {
        JsonObject decoder = new JsonObject();
        decoder.addProperty("name", name);
        decoder.addProperty("instanceCount", instanceCount);
        return decoder;
    }

    private static JsonObject describeAudioOutput(AudioTrackConfig config, int instanceCount) {
        JsonObject body = new JsonObject();
        body.addProperty("encoding", config.encoding);
        body.addProperty("encodingName", Util.getEncodingString(config.encoding));
        body.addProperty("sampleRate", config.sampleRate);
        body.addProperty("channelConfig", config.channelConfig);
        body.addProperty("tunneling", config.tunneling);
        body.addProperty("offload", config.offload);
        body.addProperty("bufferSizeBytes", config.bufferSize);
        body.addProperty("instanceCount", instanceCount);
        return body;
    }
}
