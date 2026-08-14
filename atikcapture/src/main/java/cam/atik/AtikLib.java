package cam.atik;

import com.sun.jna.*;
import com.sun.jna.ptr.IntByReference;

/** Liaison JNA vers le SDK Atik (libatikcameras.so / AtikCameras.dll), API Artemis. */
public interface AtikLib extends Library {
    AtikLib I = Native.load("atikcameras", AtikLib.class);

    int ARTEMIS_OK = 0;

    @Structure.FieldOrder({"Protocol", "nPixelsX", "nPixelsY", "PixelMicronsX", "PixelMicronsY",
            "ccdflags", "cameraflags", "Description", "Manufacturer"})
    class Properties extends Structure {
        public int Protocol;
        public int nPixelsX, nPixelsY;
        public float PixelMicronsX, PixelMicronsY;
        public int ccdflags, cameraflags;
        public byte[] Description = new byte[40];
        public byte[] Manufacturer = new byte[40];
    }

    int ArtemisDeviceCount();
    boolean ArtemisDeviceIsCamera(int iDevice);
    boolean ArtemisDeviceName(int iDevice, byte[] pName);
    Pointer ArtemisConnect(int iDevice);
    boolean ArtemisDisconnect(Pointer handle);

    int ArtemisProperties(Pointer handle, Properties prop);
    int ArtemisBin(Pointer handle, int x, int y);
    int ArtemisSubframe(Pointer handle, int x, int y, int w, int h);

    int ArtemisStartExposure(Pointer handle, float seconds);
    int ArtemisAbortExposure(Pointer handle);
    boolean ArtemisImageReady(Pointer handle);
    int ArtemisCameraState(Pointer handle);     // -1 erreur, 0 idle, 1 attente, 2 pose, 3 lecture, 4 transfert, 5 purge
    int ArtemisGetImageData(Pointer handle, IntByReference x, IntByReference y,
                            IntByReference w, IntByReference h, IntByReference binx, IntByReference biny);
    Pointer ArtemisImageBuffer(Pointer handle);

    int ArtemisTemperatureSensorInfo(Pointer handle, int sensor, IntByReference temperature); // centi-°C
    int ArtemisSetCooling(Pointer handle, int setpoint);                                      // centi-°C
    int ArtemisCoolingInfo(Pointer handle, IntByReference flags, IntByReference level,
                           IntByReference minlvl, IntByReference maxlvl, IntByReference setpoint);
    int ArtemisCoolerWarmUp(Pointer handle);
}
