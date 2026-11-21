import model.BencodeDictionary;
import model.Peer;
import model.TorrentMetadata;
import network.DhtClient;
import network.TrackerClient;
import parser.BencodeParser;
import swarm.PeerWorker;
import swarm.PieceManager;
import swarm.SeedServer;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.security.SecureRandom;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class Main {
    private static final int WORKER_THREADS = 20;
    private static final String DEFAULT_TORRENT = "../ubuntu-26.04-desktop-amd64.iso.torrent";
    private static final int DEFAULT_PIECES = 20;
    private static final int DEFAULT_SEED_PORT = 6881;

    public static void main(String[] args) {
        try {
            // 1. Parse optional CLI arguments: java Main [torrentPath] [targetPieces|all] [seedPort]
            String torrentPath = args.length >= 1 ? args[0] : DEFAULT_TORRENT;
            int seedPort = args.length >= 3 ? Integer.parseInt(args[2]) : DEFAULT_SEED_PORT;

            byte[] fileData = Files.readAllBytes(Paths.get(torrentPath));
            BencodeParser parser = new BencodeParser(fileData);
            BencodeDictionary torrentData = (BencodeDictionary) parser.parseNext();
            TorrentMetadata metadata = new TorrentMetadata(torrentData, parser.getRawInfoBytes());

            int targetPieces;
            if (args.length >= 2) {
                targetPieces = args[1].equalsIgnoreCase("all")
                        ? metadata.getPieceCount()
                        : Integer.parseInt(args[1]);
            } else {
                targetPieces = DEFAULT_PIECES;
            }
            targetPieces = Math.min(targetPieces, metadata.getPieceCount());

            String outputFile = (targetPieces == metadata.getPieceCount())
                    ? "../" + metadata.getName()
                    : "../ubuntu_swarm_test.bin";

            byte[] peerId = generatePeerId();

            System.out.println("=== Decentralized Java BitTorrent Client ===");
            System.out.println("Torrent      : " + metadata.getName());
            System.out.println("Info Hash    : " + metadata.getInfoHashHex());
            System.out.println("Peer ID      : " + new String(peerId, StandardCharsets.US_ASCII));
            System.out.println("Target       : " + targetPieces + " / " + metadata.getPieceCount() + " pieces");
            System.out.println("Output File  : " + outputFile + "\n");

            try (PieceManager pieceManager = new PieceManager(metadata, outputFile, targetPieces);
                 SeedServer seedServer = new SeedServer(seedPort, metadata, peerId, pieceManager)) {

                // 2. Start seeding immediately (serves resumed pieces and newly verified pieces live)
                seedServer.start();

                if (pieceManager.isComplete()) {
                    System.out.println("\nAll target pieces are already verified on disk. Entering seed-only mode.");
                } else {
                    // 3. Discover peers via decentralized Kademlia DHT (tracker fallback if empty)
                    List<Peer> peers;
                    try (DhtClient dht = new DhtClient()) {
                        System.out.println("\nDiscovering peers via global Kademlia DHT...");
                        peers = dht.findPeers(metadata.getInfoHash(), 60, 40);
                    }

                    if (peers.isEmpty()) {
                        System.out.println("DHT returned 0 peers. Falling back to HTTP tracker: " + metadata.getAnnounce());
                        peers = TrackerClient.getPeers(metadata, peerId);
                    }

                    if (peers.isEmpty()) {
                        System.out.println("No peers available from DHT or tracker.");
                        return;
                    }

                    int startingCompleted = pieceManager.getCompletedCount();
                    System.out.println("\nJoining swarm: " + peers.size() + " peers | "
                            + WORKER_THREADS + " parallel workers | Remaining: "
                            + (targetPieces - startingCompleted) + " pieces\n");

                    long startTime = System.currentTimeMillis();

                    ExecutorService pool = Executors.newFixedThreadPool(WORKER_THREADS, runnable -> {
                        Thread t = new Thread(runnable);
                        t.setDaemon(true);
                        return t;
                    });

                    for (Peer peer : peers) {
                        pool.submit(new PeerWorker(peer, metadata, peerId, pieceManager));
                    }
                    pool.shutdown();

                    while (!pieceManager.isComplete() && !pool.isTerminated()) {
                        Thread.sleep(250);
                    }

                    pool.shutdownNow();

                    long elapsedMs = Math.max(1, System.currentTimeMillis() - startTime);
                    int newlyDownloaded = pieceManager.getCompletedCount() - startingCompleted;
                    long downloadedBytes = (long) newlyDownloaded * metadata.getPieceLength();
                    double speedKBs = (downloadedBytes / 1024.0) / (elapsedMs / 1000.0);

                    System.out.println("\n=== Swarm Download Summary ===");
                    System.out.printf("Verified Pieces : %d / %d%n",
                            pieceManager.getCompletedCount(), pieceManager.getTargetPieces());
                    System.out.printf("Session Data    : %.2f MB (Avg: %.1f KB/s over %.2fs)%n",
                            downloadedBytes / (1024.0 * 1024.0), speedKBs, elapsedMs / 1000.0);
                }

                // 4. Keep seeding until the user presses Enter
                System.out.println("\nSeedServer active on TCP port " + seedServer.getPort()
                        + ". Press [Enter] to shut down...");
                new BufferedReader(new InputStreamReader(System.in)).readLine();

                System.out.println("Shutting down. Total bytes uploaded this session: "
                        + seedServer.getTotalBytesUploaded());
            }

        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private static byte[] generatePeerId() {
        String chars = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";
        SecureRandom random = new SecureRandom();
        StringBuilder sb = new StringBuilder("-JT0001-");
        for (int i = 0; i < 12; i++) {
            sb.append(chars.charAt(random.nextInt(chars.length())));
        }
        return sb.toString().getBytes(StandardCharsets.US_ASCII);
    }
}