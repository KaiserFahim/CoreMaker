package dev.coremaker.shared;

import javax.net.ssl.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Small RESP2 client, intentionally scoped to CoreMaker's string/lease operations. */
public final class RedisClient implements AutoCloseable {
    private final URI uri;
    private Socket socket;
    private InputStream in;
    private OutputStream out;
    public RedisClient(String address) {
        uri = URI.create(address);
        if (!Set.of("redis", "rediss").contains(uri.getScheme()) || uri.getHost() == null) throw new IllegalArgumentException("Use redis:// or rediss://host:port/db");
    }
    private void connect() throws IOException {
        socket = uri.getScheme().equals("rediss") ? SSLSocketFactory.getDefault().createSocket() : new Socket();
        socket.connect(new InetSocketAddress(uri.getHost(), uri.getPort() < 0 ? 6379 : uri.getPort()), 1500);
        socket.setSoTimeout(1500); socket.setTcpNoDelay(true);
        if (socket instanceof SSLSocket tls) {
            SSLParameters params = tls.getSSLParameters(); params.setEndpointIdentificationAlgorithm("HTTPS"); tls.setSSLParameters(params); tls.startHandshake();
        }
        in = new BufferedInputStream(socket.getInputStream()); out = new BufferedOutputStream(socket.getOutputStream());
        if (uri.getRawUserInfo() != null) {
            String[] auth = uri.getRawUserInfo().split(":", 2);
            if (auth.length == 1) raw("AUTH", decode(auth[0]));
            else if (auth[0].isEmpty()) raw("AUTH", decode(auth[1]));
            else raw("AUTH", decode(auth[0]), decode(auth[1]));
        }
        String db = uri.getPath();
        if (db != null && db.length() > 1) raw("SELECT", Integer.toString(Integer.parseInt(db.substring(1))));
    }
    private static String decode(String s) { return URLDecoder.decode(s.replace("+", "%2B"), StandardCharsets.UTF_8); }
    public synchronized Object command(String... args) throws IOException {
        try { if (socket == null || socket.isClosed()) connect(); return raw(args); }
        catch (IOException | RuntimeException e) { close(); throw e; }
    }
    private Object raw(String... args) throws IOException {
        out.write(("*" + args.length + "\r\n").getBytes(StandardCharsets.US_ASCII));
        for (String arg : args) {
            byte[] bytes = arg.getBytes(StandardCharsets.UTF_8);
            out.write(("$" + bytes.length + "\r\n").getBytes(StandardCharsets.US_ASCII)); out.write(bytes); out.write('\r'); out.write('\n');
        }
        out.flush(); return read();
    }
    private Object read() throws IOException {
        int marker = in.read(); if (marker == -1) throw new EOFException("Redis closed connection");
        String line = line();
        return switch (marker) {
            case '+' -> line;
            case '-' -> throw new IOException("Redis rejected command: " + line.split(" ", 2)[0]);
            case ':' -> Long.parseLong(line);
            case '$' -> {
                int len = Integer.parseInt(line);
                if (len == -1) yield null;
                if (len < 0 || len > 8_000_000) throw new IOException("Redis response too large");
                byte[] bytes = in.readNBytes(len);
                if (bytes.length != len || in.read() != '\r' || in.read() != '\n') throw new EOFException("Truncated Redis response");
                yield new String(bytes, StandardCharsets.UTF_8);
            }
            case '*' -> {
                int len = Integer.parseInt(line);
                if (len < -1 || len > 100000) throw new IOException("Redis array too large");
                if (len == -1) yield null;
                List<Object> result = new ArrayList<>(); for (int i = 0; i < len; i++) result.add(read()); yield result;
            }
            default -> throw new IOException("Unknown Redis response");
        };
    }
    private String line() throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        for (int c; (c = in.read()) >= 0;) {
            if (c == '\r') { if (in.read() != '\n') throw new IOException("Invalid RESP line"); return b.toString(StandardCharsets.UTF_8); }
            if (b.size() > 65536) throw new IOException("Redis line too long"); b.write(c);
        }
        throw new EOFException();
    }
    public String get(String key) throws IOException { return (String) command("GET", key); }
    public void set(String key, String value, long ttlMillis) throws IOException { command("SET", key, value, "PX", Long.toString(ttlMillis)); }
    public boolean claim(String key, String owner, long ttlMillis) throws IOException {
        return Long.valueOf(1).equals(command("EVAL", "local v=redis.call('GET',KEYS[1]); if not v or v==ARGV[1] then redis.call('PSETEX',KEYS[1],ARGV[2],ARGV[1]); return 1 end; return 0", "1", key, owner, Long.toString(ttlMillis)));
    }
    public void release(String key, String owner) throws IOException {
        command("EVAL", "if redis.call('GET',KEYS[1])==ARGV[1] then return redis.call('DEL',KEYS[1]) end; return 0", "1", key, owner);
    }
    public List<String> scan(String pattern) throws IOException {
        String cursor = "0"; List<String> keys = new ArrayList<>();
        do {
            List<?> reply = (List<?>) command("SCAN", cursor, "MATCH", pattern, "COUNT", "100");
            cursor = (String) reply.get(0); for (Object key : (List<?>) reply.get(1)) keys.add((String) key);
            if (keys.size() > 10000) throw new IOException("Too many CoreMaker keys");
        } while (!cursor.equals("0"));
        return keys;
    }
    @Override public synchronized void close() { if (socket != null) try { socket.close(); } catch (IOException ignored) {} socket = null; }
}
