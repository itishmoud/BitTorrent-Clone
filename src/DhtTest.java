import model.BencodeDictionary;
import model.Peer;
import model.TorrentMetadata;
import network.DhtClient;
import parser.BencodeParser;

import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;

public class DhtTest {
    public static void main(String[] args) {
        try {
            String filePath = "../ubuntu-26.04-desktop-amd64.iso.torrent";
            byte[] fileData = Files.readAllBytes(Paths.get(filePath));

            BencodeParser parser = new BencodeParser(fileData);
            BencodeDictionary torrentData = (BencodeDictionary) parser.parseNext();
            TorrentMetadata metadata = new TorrentMetadata(torrentData, parser.getRawInfoBytes());

            System.out.println("Target Torrent : " + metadata.getName());
            System.out.println("Info Hash      : " + metadata.getInfoHashHex());
            System.out.println("Searching global DHT (NO tracker)...\n");

            try (DhtClient dht = new DhtClient()) {
                List<Peer> peers = dht.findPeers(metadata.getInfoHash(), 10, 40);

                System.out.println("\n=== DHT Discovery Complete ===");
                System.out.println("Found " + peers.size() + " live peers without a tracker:");
                for (Peer p : peers) {
                    System.out.println("  -> " + p);
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}