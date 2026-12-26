package org.firstinspires.ftc.robotcore.internal.network;

/** Host test double for the DS link indicator only. No network implementation. */
public final class NetworkConnectionHandler {
    public static final String HOST_MARKER="TEMIROBOT_MOCK_RADIO_OUTSIDE_APK";
    private static final NetworkConnectionHandler HOST=new NetworkConnectionHandler();
    private boolean connected;
    public static NetworkConnectionHandler getInstance() { return HOST; }
    public boolean isPeerConnected() { return connected; }
    public void simulateConnection(boolean value) { connected=value; }
}
