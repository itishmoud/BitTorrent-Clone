package swarm;

import model.Peer;
import model.TorrentMetadata;
import network.PeerConnection;
import network.PeerMessage;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.BitSet;

public class PeerWorker implements Runnable {
    private static final int BLOCK_SIZE = 16384;

    private final Peer peer;
    private final TorrentMetadata metadata;
    private final byte[] peerId;
    private final PieceManager pieceManager;

    public PeerWorker(Peer peer, TorrentMetadata metadata, byte[] peerId, PieceManager pieceManager) {
        this.peer = peer;
        this.metadata = metadata;
        this.peerId = peerId;
        this.pieceManager = pieceManager;
    }

    @Override
    public void run() {
        if (pieceManager.isComplete()) {
            return;
        }

        try (PeerConnection conn = new PeerConnection(peer)) {
            conn.performHandshake(metadata.getInfoHash(), peerId);

            int totalPieces = metadata.getPieceCount();
            BitSet peerPieces = new BitSet(totalPieces);
            boolean unchoked = false;
            boolean sentInterested = false;
            int idleCycles = 0;

            while (!pieceManager.isComplete() && !Thread.currentThread().isInterrupted()) {
                // 1. Wait until we have a piece to request and the peer has unchoked us
                while ((!unchoked || !pieceManager.hasNeededPiece(peerPieces))
                        && !pieceManager.isComplete()
                        && !Thread.currentThread().isInterrupted()) {

                    // If we already know the peer's inventory but all remaining pieces are in progress elsewhere, wait briefly
                    if (unchoked && !peerPieces.isEmpty() && !pieceManager.hasNeededPiece(peerPieces)) {
                        if (++idleCycles > 20) return;
                        Thread.sleep(300);
                        continue;
                    }

                    PeerMessage msg = conn.readMessage();
                    int id = msg.getId();

                    if (id == PeerMessage.BITFIELD) {
                        applyBitfield(msg.getPayload(), peerPieces, totalPieces);
                        if (!pieceManager.hasNeededPiece(peerPieces)) {
                            return; // Peer doesn't have any pieces we still need
                        }
                    } else if (id == PeerMessage.HAVE) {
                        int idx = ByteBuffer.wrap(msg.getPayload()).getInt();
                        if (idx >= 0 && idx < totalPieces) {
                            peerPieces.set(idx);
                        }
                    } else if (id == PeerMessage.UNCHOKE) {
                        unchoked = true;
                        System.out.println("[Peer " + peer + "] UNCHOKED us — joining swarm download.");
                    } else if (id == PeerMessage.CHOKE) {
                        unchoked = false;
                    }

                    if (!sentInterested && pieceManager.hasNeededPiece(peerPieces)) {
                        conn.sendInterested();
                        sentInterested = true;
                    }
                }

                if (pieceManager.isComplete()) {
                    return;
                }

                // 2. Reserve a piece this peer owns
                int pieceIndex = pieceManager.reservePiece(peerPieces);
                if (pieceIndex == -1) {
                    if (++idleCycles > 20) return;
                    Thread.sleep(300);
                    continue;
                }
                idleCycles = 0;

                // 3. Download all 16 KB blocks; always release the piece if anything fails
                boolean verified = false;
                try {
                    int pieceLength = pieceManager.getPieceLength(pieceIndex);
                    byte[] pieceData = new byte[pieceLength];
                    int offset = 0;
                    boolean chokedMidPiece = false;

                    while (offset < pieceLength && !pieceManager.isComplete()) {
                        int blockSize = Math.min(BLOCK_SIZE, pieceLength - offset);
                        conn.sendRequest(pieceIndex, offset, blockSize);

                        while (true) {
                            PeerMessage msg = conn.readMessage();
                            int id = msg.getId();

                            if (id == PeerMessage.PIECE) {
                                ByteBuffer bb = ByteBuffer.wrap(msg.getPayload());
                                int respIndex = bb.getInt();
                                int respBegin = bb.getInt();
                                int dataLen = msg.getPayload().length - 8;

                                if (respIndex == pieceIndex && respBegin == offset) {
                                    System.arraycopy(msg.getPayload(), 8, pieceData, respBegin, dataLen);
                                    offset += dataLen;
                                    break;
                                }
                            } else if (id == PeerMessage.CHOKE) {
                                unchoked = false;
                                chokedMidPiece = true;
                                break;
                            } else if (id == PeerMessage.HAVE) {
                                int idx = ByteBuffer.wrap(msg.getPayload()).getInt();
                                if (idx >= 0 && idx < totalPieces) {
                                    peerPieces.set(idx);
                                }
                            } else if (id == PeerMessage.BITFIELD) {
                                applyBitfield(msg.getPayload(), peerPieces, totalPieces);
                            }
                        }

                        if (chokedMidPiece) {
                            break;
                        }
                    }

                    if (!chokedMidPiece && offset == pieceLength) {
                        verified = pieceManager.verifyAndSavePiece(pieceIndex, pieceData, peer.toString());
                    }
                } finally {
                    if (!verified) {
                        pieceManager.releasePiece(pieceIndex);
                    }
                }
            }
        } catch (IOException | InterruptedException ignored) {
            // Normal for unreachable/firewalled peers or clean shutdown when swarm finishes
        }
    }

    private void applyBitfield(byte[] payload, BitSet peerPieces, int totalPieces) {
        for (int i = 0; i < totalPieces; i++) {
            int byteIndex = i / 8;
            int bitIndex = 7 - (i % 8);
            if (byteIndex < payload.length && ((payload[byteIndex] >> bitIndex) & 1) == 1) {
                peerPieces.set(i);
            }
        }
    }
}