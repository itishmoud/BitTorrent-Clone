import model.BencodeDictionary;
import model.Peer;
import model.TorrentMetadata;
import network.PeerConnection;
import parser.BencodeParser;
import swarm.PieceManager;
import swarm.SeedServer;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.util.Arrays;

public class SeedTest {
    public static void main(String[] args) {
        try {
            String torrentPath = "../ubuntu-26.04-desktop-amd64.iso.torrent";
            String dataFile = "../ubuntu_swarm_test.bin";

            byte[] fileData = Files.readAllBytes(Paths.get(torrentPath));
            BencodeParser parser = new BencodeParser(fileData);
            BencodeDictionary torrentData = (BencodeDictionary) parser.parseNext();
            TorrentMetadata metadata = new TorrentMetadata(torrentData, parser.getRawInfoBytes());

            byte[] seederId = "-JT0001-SEEDER000001".getBytes(StandardCharsets.US_ASCII);
            byte[] leecherId = "-JT0001-LEECHER00001".getBytes(StandardCharsets.US_ASCII);

            try (PieceManager pieceManager = new PieceManager(metadata, dataFile, 20);
                 SeedServer seedServer = new SeedServer(6881, metadata, seederId, pieceManager)) {

                if (pieceManager.getCompletedCount() == 0) {
                    System.out.println("No verified pieces found on disk. Run Main first!");
                    return;
                }

                // 1. Start our Seeding Server on TCP port 6881
                seedServer.start();

                // 2. Connect a second BitTorrent peer directly to our own SeedServer over localhost
                System.out.println("\n[Leecher] Connecting to our SeedServer at 127.0.0.1:6881...");
                try (PeerConnection leecher = new PeerConnection(new Peer("127.0.0.1", 6881))) {
                    byte[] remoteId = leecher.performHandshake(metadata.getInfoHash(), leecherId);
                    System.out.println("[Leecher] Handshake SUCCESS with seeder: "
                            + new String(remoteId, StandardCharsets.US_ASCII));

                    PeerConnection.DownloadedPiece piece = leecher.downloadAvailablePiece(metadata);

                    byte[] expectedHash = Arrays.copyOfRange(
                            metadata.getPieces(), piece.index * 20, (piece.index + 1) * 20
                    );
                    byte[] actualHash = MessageDigest.getInstance("SHA-1").digest(piece.data);

                    System.out.println("\nExpected SHA-1 : " + bytesToHex(expectedHash));
                    System.out.println("Actual   SHA-1 : " + bytesToHex(actualHash));
                    System.out.println("Total Uploaded : " + seedServer.getTotalBytesUploaded() + " bytes");

                    if (Arrays.equals(expectedHash, actualHash)) {
                        System.out.println("\nPHASE 4 COMPLETE! Your client successfully seeded & verified Piece #" + piece.index);
                    } else {
                        System.out.println("HASH MISMATCH during seeding test!");
                    }
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private static String bytesToHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }
}