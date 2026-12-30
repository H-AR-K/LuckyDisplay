package com.lucky.display;

import android.content.Context;
import android.net.wifi.DhcpInfo;
import android.net.wifi.WifiManager;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.nio.charset.Charset;

public final class ServerDiscovery {
    private static final int DISCOVERY_PORT = 5056;
    private static final String REQUEST = "LUCKY_DISCOVER_V1";
    private static final String RESPONSE_PREFIX = "LUCKY_SERVER=";

    private ServerDiscovery() {}

    public static String discoverServer(Context context, int timeoutMs) {
        DatagramSocket socket = null;
        try {
            socket = new DatagramSocket();
            socket.setBroadcast(true);
            socket.setSoTimeout(timeoutMs);

            InetAddress broadcast = getBroadcastAddress(context);
            byte[] requestData = REQUEST.getBytes(Charset.forName("UTF-8"));
            DatagramPacket request = new DatagramPacket(
                    requestData, requestData.length, broadcast, DISCOVERY_PORT);
            socket.send(request);

            byte[] buffer = new byte[512];
            DatagramPacket response = new DatagramPacket(buffer, buffer.length);
            socket.receive(response);

            String message = new String(
                    response.getData(), response.getOffset(),
                    response.getLength(), Charset.forName("UTF-8")).trim();

            if (message.startsWith(RESPONSE_PREFIX)) {
                String url = message.substring(RESPONSE_PREFIX.length()).trim();
                if (url.startsWith("http://") && url.endsWith("/")) {
                    return url;
                }
            }
        } catch (Exception error) {
            android.util.Log.d("LuckyDiscovery",
                    "Discovery attempt failed: " + error.getMessage());
        } finally {
            if (socket != null) socket.close();
        }
        return null;
    }

    private static InetAddress getBroadcastAddress(Context context) throws Exception {
        try {
            WifiManager wifi = (WifiManager) context.getApplicationContext()
                    .getSystemService(Context.WIFI_SERVICE);
            if (wifi != null) {
                DhcpInfo dhcp = wifi.getDhcpInfo();
                if (dhcp != null && dhcp.ipAddress != 0 && dhcp.netmask != 0) {
                    int broadcastAddress =
                            (dhcp.ipAddress & dhcp.netmask) | ~dhcp.netmask;
                    byte[] bytes = new byte[] {
                            (byte) (broadcastAddress & 0xff),
                            (byte) ((broadcastAddress >> 8) & 0xff),
                            (byte) ((broadcastAddress >> 16) & 0xff),
                            (byte) ((broadcastAddress >> 24) & 0xff)
                    };
                    return InetAddress.getByAddress(bytes);
                }
            }
        } catch (Exception ignored) {
            // Use the limited broadcast address as a fallback.
        }
        return InetAddress.getByName("255.255.255.255");
    }
}
