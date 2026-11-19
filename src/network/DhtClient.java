package network;

import model.*;
import parser.BencodeEncoder;
import parser.BencodeParser;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.*;

public class DhtClient implements AutoCloseable {
    private static final int TIMEOUT_MS = 2500;

    private final DatagramSocket socket;
    private final byte[] nodeId;
    private int txCounter = 0;

    public static class GetPeersResponse {
        public final List<Peer> peers;
        public final List<DhtNode> nodes;

        public GetPeersResponse(List<Peer> peers, List<DhtNode> nodes) {
            this.peers = peers;
            this.nodes = nodes;
        }
    }

    public DhtClient() throws IOException {
        this.socket = new DatagramSocket();
        this.socket.setSoTimeout(TIMEOUT_MS);

        this.nodeId = new byte[20];
        new SecureRandom().nextBytes(this.nodeId);
    }

    public byte[] getNodeId() {
        return nodeId;
    }

    public byte[] ping(String host, int port) throws IOException {
        Map<String, BencodeElement> args = new LinkedHashMap<>();
        args.put("id", new BencodeString(nodeId));

        Map<String, BencodeElement> rMap = sendQuery(host, port, "ping", args);
        return ((BencodeString) rMap.get("id")).getBytes();
    }

    public GetPeersResponse getPeers(String host, int port, byte[] infoHash) throws IOException {
        Map<String, BencodeElement> args = new LinkedHashMap<>();
        args.put("id", new BencodeString(nodeId));
        args.put("info_hash", new BencodeString(infoHash));

        Map<String, BencodeElement> rMap = sendQuery(host, port, "get_peers", args);

        List<Peer> peers = new ArrayList<>();
        List<DhtNode> nodes = new ArrayList<>();

        // Case 1: Node has actual peers sharing this torrent ("values")
        BencodeElement valuesElem = rMap.get("values");
        if (valuesElem instanceof BencodeList) {
            for (BencodeElement item : ((BencodeList) valuesElem).getList()) {
                if (item instanceof BencodeString) {
                    byte[] b = ((BencodeString) item).getBytes();
                    if (b.length == 6) {
                        String ip = (b[0] & 0xFF) + "." + (b[1] & 0xFF) + "."
                                  + (b[2] & 0xFF) + "." + (b[3] & 0xFF);
                        int peerPort = ((b[4] & 0xFF) << 8) | (b[5] & 0xFF);
                        if (peerPort > 0) {
                            peers.add(new Peer(ip, peerPort));
                        }
                    }
                }
            }
        }

        // Case 2: Node returned closer DHT routers ("nodes" -> 26 bytes each)
        BencodeElement nodesElem = rMap.get("nodes");
        if (nodesElem instanceof BencodeString) {
            byte[] b = ((BencodeString) nodesElem).getBytes();
            for (int i = 0; i + 26 <= b.length; i += 26) {
                byte[] id = Arrays.copyOfRange(b, i, i + 20);
                String ip = (b[i + 20] & 0xFF) + "." + (b[i + 21] & 0xFF) + "."
                          + (b[i + 22] & 0xFF) + "." + (b[i + 23] & 0xFF);
                int nodePort = ((b[i + 24] & 0xFF) << 8) | (b[i + 25] & 0xFF);
                if (nodePort > 0) {
                    nodes.add(new DhtNode(id, ip, nodePort));
                }
            }
        }

        return new GetPeersResponse(peers, nodes);
    }

    public List<Peer> findPeers(byte[] infoHash, int targetPeerCount, int maxQueries) {
        String[][] bootstrapNodes = {
                {"dht.transmissionbt.com", "6881"},
                {"router.bittorrent.com", "6881"},
                {"dht.libtorrent.org", "25401"},
                {"router.utorrent.com", "6881"}
        };

        PriorityQueue<DhtNode> closestQueue = new PriorityQueue<>(
                Comparator.comparing(node -> node.distanceTo(infoHash))
        );
        Set<String> visited = new HashSet<>();
        Map<String, Peer> foundPeers = new LinkedHashMap<>();

        // 1. Seed the queue from public bootstrap routers
        for (String[] boot : bootstrapNodes) {
            String host = boot[0];
            int port = Integer.parseInt(boot[1]);
            try {
                System.out.println("Bootstrapping via " + host + ":" + port + "...");
                GetPeersResponse resp = getPeers(host, port, infoHash);
                for (Peer p : resp.peers) {
                    foundPeers.put(p.toString(), p);
                }
                for (DhtNode n : resp.nodes) {
                    if (visited.add(n.getAddressKey())) {
                        closestQueue.add(n);
                    }
                }
                System.out.println("  -> Received " + resp.nodes.size() + " closer nodes, " + resp.peers.size() + " peers.");
            } catch (Exception e) {
                System.out.println("  -> Skipped (" + e.getMessage() + ")");
            }
        }

        // 2. Iteratively query the closest unvisited nodes by XOR distance
        int queriesSent = 0;
        while (!closestQueue.isEmpty() && foundPeers.size() < targetPeerCount && queriesSent < maxQueries) {
            DhtNode current = closestQueue.poll();
            queriesSent++;

            try {
                GetPeersResponse resp = getPeers(current.getIp(), current.getPort(), infoHash);

                if (!resp.peers.isEmpty()) {
                    for (Peer p : resp.peers) {
                        foundPeers.put(p.toString(), p);
                    }
                    System.out.println("[Query #" + queriesSent + "] JACKPOT from " + current
                            + " -> +" + resp.peers.size() + " peers (total: " + foundPeers.size() + ")");
                } else {
                    System.out.println("[Query #" + queriesSent + "] " + current
                            + " -> returned " + resp.nodes.size() + " closer nodes");
                }

                for (DhtNode next : resp.nodes) {
                    if (visited.add(next.getAddressKey())) {
                        closestQueue.add(next);
                    }
                }
            } catch (Exception e) {
                System.out.println("[Query #" + queriesSent + "] " + current + " -> skipped (" + e.getMessage() + ")");
            }
        }

        return new ArrayList<>(foundPeers.values());
    }

    private Map<String, BencodeElement> sendQuery(String host, int port, String method, Map<String, BencodeElement> args) throws IOException {
        txCounter = (txCounter + 1) & 0xFFFF;
        byte[] txId = new byte[]{(byte) (txCounter >> 8), (byte) (txCounter & 0xFF)};

        Map<String, BencodeElement> query = new LinkedHashMap<>();
        query.put("t", new BencodeString(txId));
        query.put("y", bStr("q"));
        query.put("q", bStr(method));
        query.put("a", new BencodeDictionary(args));

        byte[] payload = BencodeEncoder.encode(new BencodeDictionary(query));

        InetAddress address = InetAddress.getByName(host);
        DatagramPacket sendPacket = new DatagramPacket(payload, payload.length, address, port);
        socket.send(sendPacket);

        long deadline = System.currentTimeMillis() + TIMEOUT_MS;
        byte[] buffer = new byte[4096];

        while (true) {
            long remaining = deadline - System.currentTimeMillis();
            if (remaining <= 0) {
                throw new SocketTimeoutException("Receive timed out");
            }
            socket.setSoTimeout((int) remaining);

            DatagramPacket receivePacket = new DatagramPacket(buffer, buffer.length);
            socket.receive(receivePacket);

            byte[] responseBytes = Arrays.copyOf(receivePacket.getData(), receivePacket.getLength());
            try {
                BencodeParser parser = new BencodeParser(responseBytes);
                BencodeElement parsed = parser.parseNext();
                if (!(parsed instanceof BencodeDictionary)) continue;

                Map<String, BencodeElement> respMap = ((BencodeDictionary) parsed).getMap();
                BencodeElement tElem = respMap.get("t");
                if (!(tElem instanceof BencodeString)) continue;

                if (!Arrays.equals(((BencodeString) tElem).getBytes(), txId)) continue;

                if (!"r".equals(String.valueOf(respMap.get("y")))) {
                    throw new IOException("KRPC non-response: " + respMap);
                }

                return ((BencodeDictionary) respMap.get("r")).getMap();
            } catch (IOException e) {
                throw e;
            } catch (Exception ignored) {
                // Malformed packet from a random internet node; keep listening until deadline
            }
        }
    }

    private static BencodeString bStr(String s) {
        return new BencodeString(s.getBytes(StandardCharsets.US_ASCII));
    }

    @Override
    public void close() {
        socket.close();
    }
}