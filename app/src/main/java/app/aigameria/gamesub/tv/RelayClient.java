package app.aigameria.gamesub.tv;

import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;

import javax.net.ssl.SNIHostName;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * The Game Sub relay, as a Google TV needs it.
 *
 * One WebSocket to wss://aigameria.com/ws/gamesub/CODE, written on the framework
 * alone (RFC 6455 over TLS): the phone sends each translated line as a text frame
 * and the relay passes it on without keeping it. The client reopens the socket
 * with a small growing wait when the TV loses the network, and reports every
 * state so the screen never pretends it is connected.
 */
public final class RelayClient {

  public interface Listener {
    /** "connecting", "on", "retry" or "off". */
    void onStatus(String status);

    /** One mirrored line: its original, its translation and the language code. */
    void onLine(String source, String target, String lang);
  }

  private static final String HOST = "aigameria.com";
  private static final int PORT = 443;
  private static final SecureRandom RANDOM = new SecureRandom();
  private static final int MAX_FRAME = 64 * 1024;

  private final String code;
  private final Listener listener;
  private final Handler main = new Handler(Looper.getMainLooper());
  private volatile boolean closed;
  private volatile Socket socket;
  private Thread worker;

  public RelayClient(String code, Listener listener) {
    this.code = String.valueOf(code).toUpperCase();
    this.listener = listener;
  }

  public void start() {
    if (worker != null) return;
    closed = false;
    worker = new Thread(this::run, "gamesub-relay");
    worker.setDaemon(true);
    worker.start();
  }

  public void stop() {
    closed = true;
    closeSocket();
    if (worker != null) worker.interrupt();
    worker = null;
    postStatus("off");
  }

  private void postStatus(final String status) {
    main.post(() -> {
      if (!closed) listener.onStatus(status);
    });
  }

  private void postLine(final String source, final String target, final String lang) {
    main.post(() -> {
      if (!closed) listener.onLine(source, target, lang);
    });
  }

  private void run() {
    int tries = 0;
    while (!closed) {
      postStatus(tries == 0 ? "connecting" : "retry");
      try {
        openAndRead();
        tries = 0;
      } catch (Exception error) {
        /* a dropped link or a refused handshake: the wait below tries again */
      } finally {
        closeSocket();
      }
      if (closed) break;
      tries = Math.min(tries + 1, 5);
      try {
        Thread.sleep(800L * tries);
      } catch (InterruptedException stop) {
        break;
      }
    }
    postStatus("off");
  }

  private void closeSocket() {
    Socket current = socket;
    socket = null;
    if (current != null) {
      try {
        current.close();
      } catch (Exception ignored) {
        /* already gone */
      }
    }
  }

  /** Opens the socket, upgrades it and reads frames until the link drops. */
  private void openAndRead() throws Exception {
    Socket raw = SSLSocketFactory.getDefault().createSocket();
    raw.connect(new InetSocketAddress(HOST, PORT), 10_000);
    raw.setSoTimeout(45_000);
    raw.setTcpNoDelay(true);
    socket = raw;

    if (raw instanceof SSLSocket) {
      SSLSocket tls = (SSLSocket) raw;
      SSLParameters parameters = tls.getSSLParameters();
      parameters.setEndpointIdentificationAlgorithm("HTTPS");
      try {
        parameters.setServerNames(
            java.util.Collections.<javax.net.ssl.SNIServerName>singletonList(new SNIHostName(HOST)));
      } catch (Exception ignored) {
        /* the SNI name is the host itself; the handshake carries it anyway */
      }
      tls.setSSLParameters(parameters);
      tls.startHandshake();
    }

    InputStream in = new BufferedInputStream(raw.getInputStream());
    OutputStream out = raw.getOutputStream();
    String key = handshakeKey();
    String request =
        "GET /ws/gamesub/" + code + " HTTP/1.1\r\n"
            + "Host: " + HOST + "\r\n"
            + "Upgrade: websocket\r\n"
            + "Connection: Upgrade\r\n"
            + "Sec-WebSocket-Key: " + key + "\r\n"
            + "Sec-WebSocket-Version: 13\r\n"
            + "\r\n";
    out.write(request.getBytes(StandardCharsets.US_ASCII));
    out.flush();

    String statusLine = readLine(in);
    if (statusLine == null || !statusLine.contains(" 101 ")) {
      throw new IOException("handshake refused: " + statusLine);
    }
    String header;
    do {
      header = readLine(in);
    } while (header != null && !header.isEmpty());

    postStatus("on");
    readFrames(in, out);
  }

  private static String handshakeKey() {
    byte[] bytes = new byte[16];
    RANDOM.nextBytes(bytes);
    return Base64.getEncoder().encodeToString(bytes);
  }

  private static String readLine(InputStream in) throws IOException {
    ByteArrayOutputStream line = new ByteArrayOutputStream();
    int previous = -1;
    while (true) {
      int value = in.read();
      if (value < 0) return line.size() == 0 ? null : new String(line.toByteArray(), StandardCharsets.US_ASCII);
      if (value == '\n' && previous == '\r') {
        byte[] bytes = line.toByteArray();
        return new String(bytes, 0, Math.max(0, bytes.length - 1), StandardCharsets.US_ASCII);
      }
      line.write(value);
      previous = value;
      if (line.size() > 8192) throw new IOException("header line too long");
    }
  }

  private void readFrames(InputStream in, OutputStream out) throws IOException {
    while (!closed) {
      int first = in.read();
      if (first < 0) return;
      int second = in.read();
      if (second < 0) return;
      int opcode = first & 0x0F;
      boolean masked = (second & 0x80) != 0;
      long length = second & 0x7F;
      if (length == 126) {
        length = ((long) readByte(in) << 8) | readByte(in);
      } else if (length == 127) {
        length = 0;
        for (int i = 0; i < 8; i += 1) length = (length << 8) | readByte(in);
      }
      if (length > MAX_FRAME) throw new IOException("frame too big");
      byte[] mask = masked ? readFully(in, 4) : null;
      byte[] payload = readFully(in, (int) length);
      if (masked) {
        for (int i = 0; i < payload.length; i += 1) payload[i] ^= mask[i % 4];
      }
      if (opcode == 0x8) return;
      if (opcode == 0x9) {
        writeFrame(out, 0xA, payload);
        continue;
      }
      if (opcode == 0x1) handleText(new String(payload, StandardCharsets.UTF_8));
    }
  }

  private static int readByte(InputStream in) throws IOException {
    int value = in.read();
    if (value < 0) throw new IOException("closed");
    return value;
  }

  private static byte[] readFully(InputStream in, int length) throws IOException {
    byte[] buffer = new byte[length];
    int read = 0;
    while (read < length) {
      int value = in.read(buffer, read, length - read);
      if (value < 0) throw new IOException("closed");
      read += value;
    }
    return buffer;
  }

  /** Frames from the browser side must be masked; a pong is the only one sent. */
  private static synchronized void writeFrame(OutputStream out, int opcode, byte[] payload) throws IOException {
    ByteArrayOutputStream frame = new ByteArrayOutputStream();
    frame.write(0x80 | opcode);
    int length = payload.length;
    if (length < 126) {
      frame.write(0x80 | length);
    } else if (length < 65536) {
      frame.write(0x80 | 126);
      frame.write(length >> 8);
      frame.write(length & 0xFF);
    } else {
      frame.write(0x80 | 127);
      for (int i = 7; i >= 0; i -= 1) frame.write((int) (((long) length >> (8 * i)) & 0xFF));
    }
    byte[] mask = new byte[4];
    RANDOM.nextBytes(mask);
    frame.write(mask, 0, 4);
    for (int i = 0; i < length; i += 1) frame.write(payload[i] ^ mask[i % 4]);
    out.write(frame.toByteArray());
    out.flush();
  }

  /** One mirrored line, accepted only when it is a well-formed line of this code. */
  private void handleText(String raw) {
    try {
      JSONObject json = new JSONObject(raw);
      if (json.optInt("v", 0) != 1) return;
      if (!code.equalsIgnoreCase(json.optString("code", ""))) return;
      String source = json.optString("source", "");
      String target = json.optString("target", "");
      if (source.trim().isEmpty() && target.trim().isEmpty()) return;
      String lang = json.optString("lang", "fa");
      postLine(source, target, lang.isEmpty() ? "fa" : lang);
    } catch (Exception ignored) {
      /* a frame that is not a subtitle line is skipped */
    }
  }
}
