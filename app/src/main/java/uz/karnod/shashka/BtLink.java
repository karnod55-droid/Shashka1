package uz.karnod.shashka;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothServerSocket;
import android.bluetooth.BluetoothSocket;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** A line-based Bluetooth connection between two phones. Callbacks arrive on a background thread. */
@SuppressLint("MissingPermission")
class BtLink {
    interface Listener {
        void onConnected(boolean host);
        void onLine(String line);
        void onClosed(boolean wasConnected);
    }

    private static final UUID ID = UUID.fromString("6f1d2c1e-4b7a-4c8e-9a53-5a8d3a0c7e11");

    private final Listener listener;
    private BluetoothServerSocket server;
    private BluetoothSocket socket;
    private OutputStream out;
    private volatile boolean closed, connected;

    BtLink(Listener listener) {
        this.listener = listener;
    }

    /** Waits for the other phone. Returns false if Bluetooth is not available. */
    boolean host(BluetoothAdapter adapter) {
        try {
            server = adapter.listenUsingRfcommWithServiceRecord("Shashka", ID);
        } catch (IOException | RuntimeException e) {
            return false;
        }
        new Thread(() -> {
            try {
                BluetoothSocket s = server.accept();
                server.close();
                run(s, true);
            } catch (IOException e) {
                finish();
            }
        }).start();
        return true;
    }

    void connect(BluetoothAdapter adapter, BluetoothDevice device) {
        new Thread(() -> {
            try {
                adapter.cancelDiscovery();
                BluetoothSocket s = device.createRfcommSocketToServiceRecord(ID);
                socket = s;
                s.connect();
                run(s, false);
            } catch (IOException | RuntimeException e) {
                finish();
            }
        }).start();
    }

    private void run(BluetoothSocket s, boolean host) {
        try {
            socket = s;
            out = s.getOutputStream();
            connected = true;
            listener.onConnected(host);
            BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
            String line;
            while (!closed && (line = in.readLine()) != null) listener.onLine(line);
        } catch (IOException ignored) {
            // The link broke.
        }
        finish();
    }

    void send(String line) {
        final OutputStream stream = out;
        if (stream == null) return;
        new Thread(() -> {
            try {
                synchronized (this) {
                    stream.write((line + "\n").getBytes(StandardCharsets.UTF_8));
                    stream.flush();
                }
            } catch (IOException e) {
                finish();
            }
        }).start();
    }

    private void finish() {
        boolean was = connected;
        if (closed) return;
        close();
        listener.onClosed(was);
    }

    void close() {
        closed = true;
        connected = false;
        try { if (server != null) server.close(); } catch (IOException ignored) { }
        try { if (socket != null) socket.close(); } catch (IOException ignored) { }
    }
}
