package network;

import model.*;
import parser.BencodeParser;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class TrackerClient {

    public static List<Peer> getPeers(TorrentMetadata metadata, byte[] peerId) throws Exception {
        // 1. Build the tracker announce URL with required BitTorrent parameters
        String queryUrl = metadata.getAnnounce()
                + "?info_hash=" + urlEncodeBytes(metadata.getInfoHash())
                + "&peer_id=" + urlEncodeBytes(peerId)
                + "&port=6881"
                + "&uploaded=0"
                + "&downloaded=0"
                + "&left=" + metadata.getLength()
                + "&compact=1";

        // 2. Send an HTTP GET request to the tracker
        HttpClient client = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(queryUrl))
                .GET()
                .build();

        HttpResponse<byte[]> response = client.send(request, HttpResponse.BodyHandlers.ofByteArray());

        if (response.statusCode() != 200) {
            throw new RuntimeException("Tracker returned HTTP status: " + response.statusCode());
        }

        // 3. Decode the tracker's Bencoded response using your custom parser
        BencodeParser parser = new BencodeParser(response.body());
        BencodeDictionary root = (BencodeDictionary) parser.parseNext();
        Map<String, BencodeElement> map = root.getMap();

        if (map.containsKey("failure reason")) {
            throw new RuntimeException("Tracker error: " + map.get("failure reason").toString());
        }

        // 4. Extract peers (supports both compact 6-byte format and dictionary list format)
        List<Peer> peers = new ArrayList<>();
        BencodeElement peersElement = map.get("peers");

        if (peersElement instanceof BencodeString) {
            byte[] peerBytes = ((BencodeString) peersElement).getBytes();
            for (int i = 0; i + 6 <= peerBytes.length; i += 6) {
                String ip = (peerBytes[i] & 0xFF) + "."
                          + (peerBytes[i + 1] & 0xFF) + "."
                          + (peerBytes[i + 2] & 0xFF) + "."
                          + (peerBytes[i + 3] & 0xFF);
                int port = ((peerBytes[i + 4] & 0xFF) << 8) | (peerBytes[i + 5] & 0xFF);
                peers.add(new Peer(ip, port));
            }
        } else if (peersElement instanceof BencodeList) {
            for (BencodeElement elem : ((BencodeList) peersElement).getList()) {
                Map<String, BencodeElement> peerMap = ((BencodeDictionary) elem).getMap();
                String ip = peerMap.get("ip").toString();
                int port = (int) ((BencodeInteger) peerMap.get("port")).getValue();
                peers.add(new Peer(ip, port));
            }
        }

        return peers;
    }

    // Safely percent-encodes raw binary bytes without UTF-8 corruption
    private static String urlEncodeBytes(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) {
            sb.append(String.format("%%%02X", b & 0xFF));
        }
        return sb.toString();
    }
}