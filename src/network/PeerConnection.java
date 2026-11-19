package network;

import model.Peer;
import model.TorrentMetadata;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

public class PeerConnection implements AutoCloseable {
    private static final int BLOCK_SIZE = 16384; // Standard 16 KB BitTorrent block

    private final Socket socket;
    private final DataInputStream in;
    private final DataOutputStream out;

    public static class DownloadedPiece {
        public final int index;
        public final byte[] data;

        public DownloadedPiece(int index, byte[] data) {
            this.index = index;
            this.data = data;
        }
    }

    public PeerConnection(Peer peer) throws IOException {
        this.socket = new Socket();
        this.socket.connect(new InetSocketAddress(peer.getIp(), peer.getPort()), 5000);
        this.socket.setSoTimeout(15000);

        this.in = new DataInputStream(socket.getInputStream());
        this.out = new DataOutputStream(socket.getOutputStream());
    }

    public byte[] performHandshake(byte[] infoHash, byte[] peerId) throws IOException {
        ByteBuffer buffer = ByteBuffer.allocate(68);
        buffer.put((byte) 19);
        buffer.put("BitTorrent protocol".getBytes(StandardCharsets.US_ASCII));
        buffer.put(new byte[8]);
        buffer.put(infoHash);
        buffer.put(peerId);

        out.write(buffer.array());
        out.flush();

        byte[] response = new byte[68];
        in.readFully(response);

        if (response[0] != 19) {
            throw new IOException("Invalid protocol length byte: " + response[0]);
        }

        String protocol = new String(response, 1, 19, StandardCharsets.US_ASCII);
        if (!protocol.equals("BitTorrent protocol")) {
            throw new IOException("Unexpected protocol string: " + protocol);
        }

        byte[] returnedInfoHash = Arrays.copyOfRange(response, 28, 48);
        if (!Arrays.equals(infoHash, returnedInfoHash)) {
            throw new IOException("Handshake info_hash mismatch!");
        }

        return Arrays.copyOfRange(response, 48, 68);
    }

    public PeerMessage readMessage() throws IOException {
        int length = in.readInt();
        if (length == 0) {
            return new PeerMessage(PeerMessage.KEEP_ALIVE, new byte[0]);
        }

        int id = in.readUnsignedByte();
        byte[] payload = new byte[length - 1];
        in.readFully(payload);

        return new PeerMessage(id, payload);
    }

    public void sendInterested() throws IOException {
        out.writeInt(1);
        out.writeByte(PeerMessage.INTERESTED);
        out.flush();
    }

    public void sendRequest(int pieceIndex, int begin, int blockLength) throws IOException {
        out.writeInt(13);
        out.writeByte(PeerMessage.REQUEST);
        out.writeInt(pieceIndex);
        out.writeInt(begin);
        out.writeInt(blockLength);
        out.flush();
    }

    public DownloadedPiece downloadAvailablePiece(TorrentMetadata metadata) throws IOException {
        int targetPiece = -1;
        boolean unchoked = false;
        boolean sentInterested = false;

        System.out.println("Waiting for peer's BITFIELD / HAVE and UNCHOKE...");

        // Wait until we know at least one piece the peer owns AND the peer unchokes us
        while (targetPiece == -1 || !unchoked) {
            PeerMessage msg = readMessage();
            System.out.println("  <- Received message ID=" + msg.getId() + " (" + msg.getPayload().length + " bytes)");

            if (msg.getId() == PeerMessage.BITFIELD) {
                targetPiece = findFirstPieceInBitfield(msg.getPayload(), metadata.getPieceCount());
                System.out.println("     Peer BITFIELD includes piece #" + targetPiece);
            } else if (msg.getId() == PeerMessage.HAVE) {
                targetPiece = ByteBuffer.wrap(msg.getPayload()).getInt();
                System.out.println("     Peer announced HAVE piece #" + targetPiece);
            } else if (msg.getId() == PeerMessage.UNCHOKE) {
                unchoked = true;
                System.out.println("     Peer UNCHOKED us!");
            } else if (msg.getId() == PeerMessage.CHOKE) {
                unchoked = false;
                System.out.println("     Peer CHOKED us.");
            }

            if (targetPiece != -1 && !sentInterested) {
                sendInterested();
                sentInterested = true;
                System.out.println("  -> Sent INTERESTED (targeting piece #" + targetPiece + ")");
            }
        }

        // Calculate exact size (handles the final piece if it is smaller than standard pieceLength)
        long standardPieceLen = metadata.getPieceLength();
        int totalPieces = metadata.getPieceCount();
        int pieceLength;
        if (targetPiece == totalPieces - 1) {
            long remainder = metadata.getLength() % standardPieceLen;
            pieceLength = (int) (remainder == 0 ? standardPieceLen : remainder);
        } else {
            pieceLength = (int) standardPieceLen;
        }

        System.out.println("Starting download of Piece #" + targetPiece + " (" + pieceLength + " bytes)...");

        byte[] pieceData = new byte[pieceLength];
        int offset = 0;

        while (offset < pieceLength) {
            int currentBlockSize = Math.min(BLOCK_SIZE, pieceLength - offset);
            sendRequest(targetPiece, offset, currentBlockSize);

            while (true) {
                PeerMessage msg = readMessage();
                if (msg.getId() == PeerMessage.PIECE) {
                    ByteBuffer bb = ByteBuffer.wrap(msg.getPayload());
                    int respIndex = bb.getInt();
                    int respBegin = bb.getInt();
                    int dataLength = msg.getPayload().length - 8;

                    if (respIndex == targetPiece && respBegin == offset) {
                        System.arraycopy(msg.getPayload(), 8, pieceData, respBegin, dataLength);
                        offset += dataLength;
                        System.out.println("Downloaded block: " + offset + " / " + pieceLength + " bytes");
                        break;
                    }
                } else if (msg.getId() == PeerMessage.CHOKE) {
                    throw new IOException("Peer choked us mid-download!");
                } else {
                    System.out.println("  <- Ignoring message ID=" + msg.getId() + " during transfer");
                }
            }
        }

        return new DownloadedPiece(targetPiece, pieceData);
    }

    private int findFirstPieceInBitfield(byte[] bitfield, int totalPieces) {
        for (int i = 0; i < totalPieces; i++) {
            int byteIndex = i / 8;
            int bitIndex = 7 - (i % 8); // High bit of byte 0 corresponds to piece 0
            if (byteIndex < bitfield.length && ((bitfield[byteIndex] >> bitIndex) & 1) == 1) {
                return i;
            }
        }
        return -1;
    }

    @Override
    public void close() throws IOException {
        socket.close();
    }
}