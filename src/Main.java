import model.BencodeDictionary;
import model.Peer;
import model.TorrentMetadata;
import network.DhtClient;
import network.PeerConnection;
import parser.BencodeParser;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.List;

public class Main {
    public static void main(String[] args) {
        try {
            String filePath = "../ubuntu-26.04-desktop-amd64.iso.torrent";
            byte[] fileData = Files.readAllBytes(Paths.get(filePath));

            BencodeParser parser = new BencodeParser(fileData);
            BencodeDictionary torrentData = (BencodeDictionary) parser.parseNext();
            TorrentMetadata metadata = new TorrentMetadata(torrentData, parser.getRawInfoBytes());

            byte[] peerId = "-JT0001-123456789012".getBytes(StandardCharsets.US_ASCII);

            // Phase 3: Discover peers purely through the decentralized DHT (no tracker)
            List<Peer> peers;
            try (DhtClient dht = new DhtClient()) {
                System.out.println("Discovering peers via global DHT...");
                peers = dht.findPeers(metadata.getInfoHash(), 20, 40);
            }

            if (peers.isEmpty()) {
                System.out.println("No peers found via DHT.");
                return;
            }

            System.out.println("\nAttempting trackerless download from " + peers.size() + " DHT peers...");

            // Try peers one by one (random home peers may be behind firewalls or choked)
            for (Peer targetPeer : peers) {
                System.out.println("\nTrying peer: " + targetPeer);
                try (PeerConnection connection = new PeerConnection(targetPeer)) {
                    byte[] remotePeerId = connection.performHandshake(metadata.getInfoHash(), peerId);
                    System.out.println("Handshake SUCCESS! Remote Peer: "
                            + new String(remotePeerId, StandardCharsets.US_ASCII));

                    PeerConnection.DownloadedPiece piece = connection.downloadAvailablePiece(metadata);

                    byte[] expectedHash = Arrays.copyOfRange(
                            metadata.getPieces(), piece.index * 20, (piece.index + 1) * 20
                    );
                    byte[] actualHash = MessageDigest.getInstance("SHA-1").digest(piece.data);

                    System.out.println("Expected SHA-1: " + bytesToHex(expectedHash));
                    System.out.println("Actual   SHA-1: " + bytesToHex(actualHash));

                    if (Arrays.equals(expectedHash, actualHash)) {
                        String outFile = "../dht_piece_" + piece.index + ".bin";
                        Files.write(Paths.get(outFile), piece.data);
                        System.out.println("\nPHASE 3 VERIFIED! Trackerless download saved to " + outFile);
                        return;
                    } else {
                        System.out.println("Hash mismatch from " + targetPeer + ", trying next peer...");
                    }
                } catch (Exception e) {
                    System.out.println("Skipped " + targetPeer + " (" + e.getMessage() + ")");
                }
            }

            System.out.println("Tried all discovered peers without completing a piece.");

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