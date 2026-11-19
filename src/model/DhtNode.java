package model;

import java.math.BigInteger;

public class DhtNode {
    private final byte[] id;
    private final String ip;
    private final int port;

    public DhtNode(byte[] id, String ip, int port) {
        this.id = id;
        this.ip = ip;
        this.port = port;
    }

    public byte[] getId() { return id; }
    public String getIp() { return ip; }
    public int getPort() { return port; }

    public String getAddressKey() {
        return ip + ":" + port;
    }

    // Kademlia distance: treat (nodeId XOR targetHash) as an unsigned 160-bit integer
    public BigInteger distanceTo(byte[] targetHash) {
        byte[] xor = new byte[20];
        for (int i = 0; i < 20; i++) {
            xor[i] = (byte) (id[i] ^ targetHash[i]);
        }
        return new BigInteger(1, xor);
    }

    @Override
    public String toString() {
        return ip + ":" + port;
    }
}