package swarm;

import model.TorrentMetadata;
import network.PeerMessage;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

public class SeedServer implements AutoCloseable {
    private final ServerSocket serverSocket;
    private final TorrentMetadata metadata;
    private final byte[] peerId;
    private final PieceManager pieceManager;
    private final ExecutorService clientPool;
    private final AtomicLong totalBytesUploaded = new AtomicLong(0);
    private volatile boolean running = true;

    public SeedServer(int port, TorrentMetadata metadata, byte[] peerId, PieceManager pieceManager) throws IOException {
        this.serverSocket = new ServerSocket(port);
        this.metadata = metadata;
        this.peerId = peerId;
        this.pieceManager = pieceManager;
        this.clientPool = Executors.newCachedThreadPool(runnable -> {
            Thread t = new Thread(runnable);
            t.setDaemon(true);
            return t;
        });
    }

    public int getPort() {
        return serverSocket.getLocalPort();
    }

    public long getTotalBytesUploaded() {
        return totalBytesUploaded.get();
    }

    public void start() {
        Thread acceptThread = new Thread(() -> {
            System.out.println("[SeedServer] Listening for incoming peers on TCP port " + getPort() + "...");
            while (running) {
                try {
                    Socket client = serverSocket.accept();
                    clientPool.submit(() -> handlePeer(client));
                } catch (IOException e) {
                    if (running) {
                        System.out.println("[SeedServer] Accept error: " + e.getMessage());
                    }
                }
            }
        });
        acceptThread.setDaemon(true);
        acceptThread.start();
    }

    private void handlePeer(Socket socket) {
        String remoteAddr = socket.getRemoteSocketAddress().toString();
        try (socket) {
            socket.setSoTimeout(15000);
            DataInputStream in = new DataInputStream(socket.getInputStream());
            DataOutputStream out = new DataOutputStream(socket.getOutputStream());

            // 1. Read and validate incoming 68-byte BitTorrent handshake
            byte[] incoming = new byte[68];
            in.readFully(incoming);

            if (incoming[0] != 19) return;
            String protocol = new String(incoming, 1, 19, StandardCharsets.US_ASCII);
            if (!protocol.equals("BitTorrent protocol")) return;

            byte[] incomingInfoHash = Arrays.copyOfRange(incoming, 28, 48);
            if (!Arrays.equals(metadata.getInfoHash(), incomingInfoHash)) {
                System.out.println("[SeedServer] Rejected " + remoteAddr + " (wrong info_hash)");
                return;
            }

            String remotePeerId = new String(Arrays.copyOfRange(incoming, 48, 68), StandardCharsets.US_ASCII);
            System.out.println("[SeedServer] Accepted peer " + remoteAddr + " (" + remotePeerId + ")");

            // 2. Reply with our 68-byte handshake
            ByteBuffer hs = ByteBuffer.allocate(68);
            hs.put((byte) 19);
            hs.put("BitTorrent protocol".getBytes(StandardCharsets.US_ASCII));
            hs.put(new byte[8]);
            hs.put(metadata.getInfoHash());
            hs.put(peerId);
            out.write(hs.array());
            out.flush();

            // 3. Send our BITFIELD so the leecher knows which verified pieces we can serve
            byte[] bitfield = pieceManager.buildBitfield();
            out.writeInt(1 + bitfield.length);
            out.writeByte(PeerMessage.BITFIELD);
            out.write(bitfield);
            out.flush();

            // 4. Process wire messages (INTERESTED -> UNCHOKE, REQUEST -> PIECE)
            while (running) {
                int length = in.readInt();
                if (length == 0) {
                    continue; // KEEP_ALIVE
                }

                int id = in.readUnsignedByte();
                byte[] payload = new byte[length - 1];
                in.readFully(payload);

                if (id == PeerMessage.INTERESTED) {
                    System.out.println("[SeedServer] Peer " + remoteAddr + " is INTERESTED -> sending UNCHOKE");
                    out.writeInt(1);
                    out.writeByte(PeerMessage.UNCHOKE);
                    out.flush();
                } else if (id == PeerMessage.REQUEST && payload.length == 12) {
                    ByteBuffer bb = ByteBuffer.wrap(payload);
                    int pieceIndex = bb.getInt();
                    int begin = bb.getInt();
                    int blockLen = bb.getInt();

                    byte[] block = pieceManager.readBlock(pieceIndex, begin, blockLen);
                    if (block != null) {
                        out.writeInt(9 + block.length); // 1 (ID) + 4 (index) + 4 (begin) + data
                        out.writeByte(PeerMessage.PIECE);
                        out.writeInt(pieceIndex);
                        out.writeInt(begin);
                        out.write(block);
                        out.flush();

                        totalBytesUploaded.addAndGet(block.length);
                    }
                }
            }
        } catch (IOException ignored) {
            // Peer disconnected normally after finishing transfer
        }
    }

    @Override
    public void close() throws IOException {
        running = false;
        serverSocket.close();
        clientPool.shutdownNow();
    }
}