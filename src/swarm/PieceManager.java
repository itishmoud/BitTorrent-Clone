package swarm;

import model.TorrentMetadata;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.BitSet;

public class PieceManager implements AutoCloseable {

    private enum PieceState {
        MISSING,
        IN_PROGRESS,
        VERIFIED
    }

    private final TorrentMetadata metadata;
    private final int targetPieces;
    private final PieceState[] states;
    private final RandomAccessFile outputFile;
    private int completedCount = 0;

    public PieceManager(TorrentMetadata metadata, String outputPath, int requestedPieces) throws IOException {
        this.metadata = metadata;
        this.targetPieces = Math.min(requestedPieces, metadata.getPieceCount());
        this.states = new PieceState[this.targetPieces];
        Arrays.fill(this.states, PieceState.MISSING);
        this.outputFile = new RandomAccessFile(outputPath, "rw");

        scanExistingFile();
    }

    // Checks existing file on disk so downloads can resume and verified pieces can be seeded immediately
    private void scanExistingFile() throws IOException {
        long fileLen = outputFile.length();
        if (fileLen == 0) {
            return;
        }

        try {
            MessageDigest sha1 = MessageDigest.getInstance("SHA-1");
            for (int i = 0; i < targetPieces; i++) {
                long offset = (long) i * metadata.getPieceLength();
                int pieceLen = getPieceLength(i);

                if (offset + pieceLen > fileLen) {
                    continue;
                }

                byte[] buffer = new byte[pieceLen];
                outputFile.seek(offset);
                outputFile.readFully(buffer);

                byte[] expectedHash = Arrays.copyOfRange(metadata.getPieces(), i * 20, (i + 1) * 20);
                sha1.reset();
                byte[] actualHash = sha1.digest(buffer);

                if (Arrays.equals(expectedHash, actualHash)) {
                    states[i] = PieceState.VERIFIED;
                    completedCount++;
                }
            }

            if (completedCount > 0) {
                System.out.println("[PieceManager] Resumed " + completedCount + "/" + targetPieces
                        + " verified pieces already on disk.");
            }
        } catch (Exception e) {
            throw new IOException("Failed to scan existing file: " + e.getMessage(), e);
        }
    }

    public int getTargetPieces() {
        return targetPieces;
    }

    public synchronized int getCompletedCount() {
        return completedCount;
    }

    public synchronized boolean isComplete() {
        return completedCount >= targetPieces;
    }

    public synchronized boolean hasNeededPiece(BitSet peerPieces) {
        for (int i = 0; i < targetPieces; i++) {
            if (states[i] == PieceState.MISSING && peerPieces.get(i)) {
                return true;
            }
        }
        return false;
    }

    public synchronized int reservePiece(BitSet peerPieces) {
        for (int i = 0; i < targetPieces; i++) {
            if (states[i] == PieceState.MISSING && peerPieces.get(i)) {
                states[i] = PieceState.IN_PROGRESS;
                return i;
            }
        }
        return -1;
    }

    public synchronized void releasePiece(int index) {
        if (index >= 0 && index < targetPieces && states[index] == PieceState.IN_PROGRESS) {
            states[index] = PieceState.MISSING;
        }
    }

    public int getPieceLength(int pieceIndex) {
        long standardLen = metadata.getPieceLength();
        if (pieceIndex == metadata.getPieceCount() - 1) {
            long remainder = metadata.getLength() % standardLen;
            return (int) (remainder == 0 ? standardLen : remainder);
        }
        return (int) standardLen;
    }

    public boolean verifyAndSavePiece(int pieceIndex, byte[] pieceData, String peerLabel) {
        try {
            byte[] expectedHash = Arrays.copyOfRange(
                    metadata.getPieces(), pieceIndex * 20, (pieceIndex + 1) * 20
            );
            byte[] actualHash = MessageDigest.getInstance("SHA-1").digest(pieceData);

            if (!Arrays.equals(expectedHash, actualHash)) {
                System.out.println("[Swarm] Hash MISMATCH on Piece #" + pieceIndex + " from " + peerLabel);
                releasePiece(pieceIndex);
                return false;
            }

            synchronized (this) {
                if (states[pieceIndex] == PieceState.VERIFIED) {
                    return true;
                }

                long fileOffset = (long) pieceIndex * metadata.getPieceLength();
                outputFile.seek(fileOffset);
                outputFile.write(pieceData);

                states[pieceIndex] = PieceState.VERIFIED;
                completedCount++;

                double percent = (completedCount * 100.0) / targetPieces;
                System.out.printf("[Swarm] Piece #%d VERIFIED from %s | Progress: %d/%d (%.1f%%)%n",
                        pieceIndex, peerLabel, completedCount, targetPieces, percent);
                return true;
            }
        } catch (Exception e) {
            releasePiece(pieceIndex);
            return false;
        }
    }

    // Builds a BitTorrent-spec BITFIELD byte array advertising all VERIFIED pieces we own
    public synchronized byte[] buildBitfield() {
        int totalPieces = metadata.getPieceCount();
        byte[] bitfield = new byte[(totalPieces + 7) / 8];

        for (int i = 0; i < targetPieces; i++) {
            if (states[i] == PieceState.VERIFIED) {
                int byteIndex = i / 8;
                int bitIndex = 7 - (i % 8);
                bitfield[byteIndex] |= (1 << bitIndex);
            }
        }
        return bitfield;
    }

    // Safely reads a requested block of a VERIFIED piece from disk to upload to a peer
    public synchronized byte[] readBlock(int pieceIndex, int begin, int length) throws IOException {
        if (pieceIndex < 0 || pieceIndex >= targetPieces || states[pieceIndex] != PieceState.VERIFIED) {
            return null;
        }

        int pieceLen = getPieceLength(pieceIndex);
        if (begin < 0 || length <= 0 || length > 32768 || begin + length > pieceLen) {
            return null;
        }

        byte[] block = new byte[length];
        long fileOffset = (long) pieceIndex * metadata.getPieceLength() + begin;
        outputFile.seek(fileOffset);
        outputFile.readFully(block);
        return block;
    }

    @Override
    public synchronized void close() throws IOException {
        outputFile.close();
    }
}