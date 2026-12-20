package com.fongmi.android.tv.dlna;

import org.apache.hc.core5.http.ClassicHttpRequest;
import org.apache.hc.core5.http.ClassicHttpResponse;
import org.apache.hc.core5.http.ContentLengthStrategy;
import org.apache.hc.core5.http.Header;
import org.apache.hc.core5.http.HttpEntity;
import org.apache.hc.core5.http.HttpException;
import org.apache.hc.core5.http.HttpHeaders;
import org.apache.hc.core5.http.HttpMessage;
import org.apache.hc.core5.http.HttpStatus;
import org.apache.hc.core5.http.ProtocolException;
import org.apache.hc.core5.http.config.Http1Config;
import org.apache.hc.core5.http.impl.io.DefaultBHttpServerConnectionFactory;
import org.apache.hc.core5.http.io.HttpServerConnection;
import org.apache.hc.core5.http.io.entity.ByteArrayEntity;
import org.apache.hc.core5.http.io.entity.EntityUtils;
import org.apache.hc.core5.http.message.BasicClassicHttpResponse;
import org.apache.hc.core5.http.message.MessageSupport;
import org.apache.hc.core5.io.Closer;
import org.jupnp.model.message.Connection;
import org.jupnp.model.message.StreamRequestMessage;
import org.jupnp.model.message.StreamResponseMessage;
import org.jupnp.model.message.UpnpHeaders;
import org.jupnp.model.message.UpnpMessage;
import org.jupnp.model.message.UpnpRequest;
import org.jupnp.model.message.UpnpResponse;
import org.jupnp.protocol.ProtocolFactory;
import org.jupnp.transport.Router;
import org.jupnp.transport.spi.InitializationException;
import org.jupnp.transport.spi.StreamServer;
import org.jupnp.transport.spi.StreamServerConfiguration;
import org.jupnp.transport.spi.UpnpStream;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.net.URI;
import java.util.HashSet;
import java.util.Set;

public class SocketHttpStreamServer implements StreamServer<SocketHttpStreamServer.Configuration> {

    private static final int MAX_BODY_BYTES = 1024 * 1024;
    private static final int MAX_HEADER_BYTES = 64 * 1024;
    private static final DefaultBHttpServerConnectionFactory HTTP_CONNECTION_FACTORY = DefaultBHttpServerConnectionFactory.builder()
            .http1Config(Http1Config.custom().setMaxLineLength(8 * 1024).setMaxHeaderCount(100).setMaxEmptyLineCount(1).build())
            .incomingContentLengthStrategy(SocketHttpStreamServer::getRequestContentLength)
            .build();

    private final Configuration configuration;
    private final Set<Socket> sockets = new HashSet<>();
    private ServerSocket serverSocket;
    private volatile boolean stopped;
    private Router router;

    public SocketHttpStreamServer(Configuration configuration) {
        this.configuration = configuration;
    }

    @Override
    public Configuration getConfiguration() {
        return configuration;
    }

    @Override
    public void init(InetAddress bindAddress, Router router) throws InitializationException {
        try {
            serverSocket = bindSocket(new InetSocketAddress(bindAddress, configuration.getListenPort()));
            this.router = router;
        } catch (IOException e) {
            throw new InitializationException("Could not bind HTTP server socket on " + bindAddress, e);
        }
    }

    private static ServerSocket bindSocket(InetSocketAddress address) throws IOException {
        ServerSocket socket = new ServerSocket();
        try {
            socket.setReuseAddress(true);
            socket.bind(address, 50);
            return socket;
        } catch (IOException | RuntimeException e) {
            try {
                socket.close();
            } catch (IOException cleanup) {
                e.addSuppressed(cleanup);
            }
            throw e;
        }
    }

    @Override
    public int getPort() {
        return serverSocket != null ? serverSocket.getLocalPort() : -1;
    }

    @Override
    public void stop() {
        synchronized (sockets) {
            stopped = true;
            for (Socket socket : sockets) Closer.closeQuietly(socket);
            sockets.clear();
        }
        Closer.closeQuietly(serverSocket);
    }

    @Override
    public void run() {
        while (!stopped) {
            try {
                dispatchSocket(serverSocket.accept());
            } catch (SocketException e) {
                break;
            } catch (IOException ignored) {
            }
        }
    }

    private void dispatchSocket(Socket socket) throws SocketException {
        try {
            synchronized (sockets) {
                if (stopped) {
                    Closer.closeQuietly(socket);
                    return;
                }
                sockets.add(socket);
            }
            socket.setSoTimeout(30_000);
            router.received(new SocketUpnpStream(router.getProtocolFactory(), socket));
        } catch (SocketException | RuntimeException | Error e) {
            releaseSocket(socket);
            throw e;
        }
    }

    private void releaseSocket(Socket socket) {
        synchronized (sockets) {
            sockets.remove(socket);
        }
        Closer.closeQuietly(socket);
    }

    private static long getRequestContentLength(HttpMessage request) throws HttpException {
        if (request.containsHeader(HttpHeaders.TRANSFER_ENCODING)) throw new ProtocolException("Unsupported Transfer-Encoding");
        long length = MessageSupport.getContentLength(request);
        if (length > MAX_BODY_BYTES) throw new ProtocolException("HTTP body too large");
        return length >= 0 ? length : ContentLengthStrategy.UNDEFINED;
    }

    private static boolean shouldCopyHeader(String name) {
        return name != null && !HttpHeaders.CONTENT_LENGTH.equalsIgnoreCase(name) && !HttpHeaders.TRANSFER_ENCODING.equalsIgnoreCase(name) && !HttpHeaders.CONNECTION.equalsIgnoreCase(name);
    }

    private class SocketUpnpStream extends UpnpStream {

        private final Socket socket;

        SocketUpnpStream(ProtocolFactory protocolFactory, Socket socket) {
            super(protocolFactory);
            this.socket = socket;
        }

        @Override
        public void run() {
            try {
                HttpServerConnection connection = HTTP_CONNECTION_FACTORY.createConnection(socket);
                StreamRequestMessage request = readRequest(connection);
                if (request == null) return;
                sendResponse(connection, process(request));
            } catch (Exception e) {
                responseException(e);
            } finally {
                releaseSocket(socket);
            }
        }

        @Override
        public void rejected(Throwable failure) {
            releaseSocket(socket);
        }

        private StreamRequestMessage readRequest(HttpServerConnection connection) throws IOException, HttpException {
            ClassicHttpRequest request = connection.receiveRequestHeader();
            if (request == null) return null;
            UpnpRequest.Method method = UpnpRequest.Method.getByHttpName(request.getMethod());
            StreamRequestMessage message = new StreamRequestMessage(method, URI.create(request.getRequestUri()));
            message.setConnection(new SocketConnection(socket));
            message.setHeaders(readHeaders(request.getHeaders()));
            connection.receiveRequestEntity(request);
            readBody(message, request.getEntity());
            return message;
        }

        private UpnpHeaders readHeaders(Header[] source) throws ProtocolException {
            UpnpHeaders headers = new UpnpHeaders();
            int size = 0;
            for (Header header : source) {
                size += header.getName().length() + header.getValue().length() + 4;
                if (size > MAX_HEADER_BYTES) throw new ProtocolException("HTTP headers too large");
                headers.add(header.getName(), header.getValue());
            }
            return headers;
        }

        private void readBody(StreamRequestMessage request, HttpEntity entity) throws IOException {
            if (entity == null || entity.getContentLength() == 0) return;
            byte[] body = EntityUtils.toByteArray(entity, MAX_BODY_BYTES);
            if (request.isContentTypeMissingOrText()) request.setBodyCharacters(body);
            else request.setBody(UpnpMessage.BodyType.BYTES, body);
        }

        private void sendResponse(HttpServerConnection connection, StreamResponseMessage message) throws IOException, HttpException {
            ClassicHttpResponse response = createResponse(message);
            HttpEntity entity = response.getEntity();
            response.addHeader(HttpHeaders.CONTENT_LENGTH, entity == null ? 0 : entity.getContentLength());
            response.addHeader(HttpHeaders.CONNECTION, "close");
            connection.sendResponseHeader(response);
            connection.sendResponseEntity(response);
            connection.flush();
            responseSent(message);
        }

        private ClassicHttpResponse createResponse(StreamResponseMessage message) {
            if (message == null) return new BasicClassicHttpResponse(HttpStatus.SC_NOT_FOUND);
            UpnpResponse status = message.getOperation();
            ClassicHttpResponse response = new BasicClassicHttpResponse(status.getStatusCode(), status.getStatusMessage());
            message.getHeaders().forEach((name, values) -> {
                if (shouldCopyHeader(name)) values.forEach(value -> response.addHeader(name, value));
            });
            byte[] body = message.getBodyBytes();
            if (body != null && body.length > 0) response.setEntity(new ByteArrayEntity(body, null));
            return response;
        }
    }

    private record SocketConnection(Socket socket) implements Connection {

        @Override
        public boolean isOpen() {
            return !socket.isClosed();
        }

        @Override
        public InetAddress getRemoteAddress() {
            return socket.getInetAddress();
        }

        @Override
        public InetAddress getLocalAddress() {
            return socket.getLocalAddress();
        }
    }

    public record Configuration(int listenPort) implements StreamServerConfiguration {

        @Override
        public int getListenPort() {
            return listenPort;
        }
    }
}
