package model;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Map;

public class TorrentMetadata {
    private final String announce;
    private final String name;
    private final long length;
    private final long pieceLength;
    private final byte[] pieces;
    private final byte[] infoHash;

    public TorrentMetadata(BencodeDictionary root, byte[] rawInfoBytes) throws NoSuchAlgorithmException {
        Map<String, BencodeElement> rootMap = root.getMap();
        this.announce = rootMap.get("announce").toString();

        BencodeDictionary infoDict = (BencodeDictionary) rootMap.get("info");
        Map<String, BencodeElement> infoMap = infoDict.getMap();

        this.name = infoMap.get("name").toString();
        this.length = ((BencodeInteger) infoMap.get("length")).getValue();
        this.pieceLength = ((BencodeInteger) infoMap.get("piece length")).getValue();
        this.pieces = ((BencodeString) infoMap.get("pieces")).getBytes();

        // Compute the 20-byte SHA-1 info_hash
        MessageDigest sha1 = MessageDigest.getInstance("SHA-1");
        this.infoHash = sha1.digest(rawInfoBytes);
    }

    public String getAnnounce() { return announce; }
    public String getName() { return name; }
    public long getLength() { return length; }
    public long getPieceLength() { return pieceLength; }
    public byte[] getPieces() { return pieces; }
    public byte[] getInfoHash() { return infoHash; }

    // Each piece hash is exactly 20 bytes (SHA-1)
    public int getPieceCount() {
        return pieces.length / 20;
    }

    // Converts the 20 raw hash bytes into a readable 40-character hex string
    public String getInfoHashHex() {
        StringBuilder sb = new StringBuilder();
        for (byte b : infoHash) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }
}