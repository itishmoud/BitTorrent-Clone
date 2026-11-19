import model.BencodeDictionary;
import model.Peer;
import model.TorrentMetadata;
import network.PeerConnection;
import network.TrackerClient;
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

            System.out.println("Querying tracker: " + metadata.getAnnounce());
            List<Peer> peers = TrackerClient.getPeers(metadata, peerId);

            if (peers.isEmpty()) {
                System.out.println("No peers returned by tracker.");
                return;
            }

            Peer targetPeer = peers.get(0);
            System.out.println("Connecting to peer: " + targetPeer);

            try (PeerConnection connection = new PeerConnection(targetPeer)) {
                byte[] remotePeerId = connection.performHandshake(metadata.getInfoHash(), peerId);
                System.out.println("Handshake SUCCESS! Remote Peer: " + new String(remotePeerId, StandardCharsets.US_ASCII));

                PeerConnection.DownloadedPiece piece = connection.downloadAvailablePiece(metadata);

                byte[] expectedHash = Arrays.copyOfRange(metadata.getPieces(), piece.index * 20, (piece.index + 1) * 20);
                byte[] actualHash = MessageDigest.getInstance("SHA-1").digest(piece.data);

                System.out.println("\nExpected SHA-1: " + bytesToHex(expectedHash));
                System.out.println("Actual   SHA-1: " + bytesToHex(actualHash));

                if (Arrays.equals(expectedHash, actualHash)) {
                    String outFile = "../piece_" + piece.index + ".bin";
                    Files.write(Paths.get(outFile), piece.data);
                    System.out.println("HASH VERIFIED! Saved Piece #" + piece.index + " to " + outFile);
                } else {
                    System.out.println("HASH MISMATCH! Downloaded data was corrupted.");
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