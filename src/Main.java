import model.BencodeDictionary;
import model.Peer;
import model.TorrentMetadata;
import network.DhtClient;
import parser.BencodeParser;
import swarm.PeerWorker;
import swarm.PieceManager;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class Main {
    private static final int WORKER_THREADS = 20;
    private static final int TARGET_PIECES = 20; // ~5.2 MB test slice (set to metadata.getPieceCount() for full ISO)

    public static void main(String[] args) {
        try {
            String filePath = "../ubuntu-26.04-desktop-amd64.iso.torrent";
            byte[] fileData = Files.readAllBytes(Paths.get(filePath));

            BencodeParser parser = new BencodeParser(fileData);
            BencodeDictionary torrentData = (BencodeDictionary) parser.parseNext();
            TorrentMetadata metadata = new TorrentMetadata(torrentData, parser.getRawInfoBytes());

            byte[] peerId = "-JT0001-123456789012".getBytes(StandardCharsets.US_ASCII);

            // 1. Discover peers through the decentralized DHT
            List<Peer> peers;
            try (DhtClient dht = new DhtClient()) {
                System.out.println("Discovering peers via global DHT...");
                peers = dht.findPeers(metadata.getInfoHash(), 60, 40);
            }

            if (peers.isEmpty()) {
                System.out.println("No peers found via DHT.");
                return;
            }

            String outputFile = "../ubuntu_swarm_test.bin";
            System.out.println("\nStarting Phase 4 Swarm: " + peers.size() + " peers | "
                    + WORKER_THREADS + " parallel workers | Target: " + TARGET_PIECES + " pieces\n");

            long startTime = System.currentTimeMillis();

            // 2. Launch parallel peer workers using daemon threads so JVM exits cleanly once target is reached
            ExecutorService pool = Executors.newFixedThreadPool(WORKER_THREADS, runnable -> {
                Thread t = new Thread(runnable);
                t.setDaemon(true);
                return t;
            });

            try (PieceManager pieceManager = new PieceManager(metadata, outputFile, TARGET_PIECES)) {
                for (Peer peer : peers) {
                    pool.submit(new PeerWorker(peer, metadata, peerId, pieceManager));
                }
                pool.shutdown();

                while (!pieceManager.isComplete() && !pool.isTerminated()) {
                    Thread.sleep(250);
                }

                pool.shutdownNow();

                long elapsedMs = Math.max(1, System.currentTimeMillis() - startTime);
                long downloadedBytes = (long) pieceManager.getCompletedCount() * metadata.getPieceLength();
                double speedKBs = (downloadedBytes / 1024.0) / (elapsedMs / 1000.0);

                System.out.println("\n=== Swarm Download Summary ===");
                System.out.printf("Verified Pieces : %d / %d%n",
                        pieceManager.getCompletedCount(), pieceManager.getTargetPieces());
                System.out.printf("Data Written    : %.2f MB -> %s%n",
                        downloadedBytes / (1024.0 * 1024.0), outputFile);
                System.out.printf("Elapsed Time    : %.2f seconds (Avg: %.1f KB/s)%n",
                        elapsedMs / 1000.0, speedKBs);
            }

        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}