package cam.asi;

import com.sun.jna.*;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.NativeLongByReference;

/** Liaison JNA vers le SDK ZWO (libASICamera2.so / ASICamera2.dll). */
public interface ASILib extends Library {
    ASILib I = Native.load("ASICamera2", ASILib.class);

    @Structure.FieldOrder({"Name", "CameraID", "MaxHeight", "MaxWidth", "IsColorCam", "BayerPattern",
            "SupportedBins", "SupportedVideoFormat", "PixelSize", "MechanicalShutter", "ST4Port",
            "IsCoolerCam", "IsUSB3Host", "IsUSB3Camera", "ElecPerADU", "BitDepth", "IsTriggerCam", "Unused"})
    class CameraInfo extends Structure {
        public byte[] Name = new byte[64];
        public int CameraID;
        public NativeLong MaxHeight = new NativeLong(0), MaxWidth = new NativeLong(0);
        public int IsColorCam, BayerPattern;               // 0 RGGB, 1 BGGR, 2 GRBG, 3 GBRG
        public int[] SupportedBins = new int[16];
        public int[] SupportedVideoFormat = new int[8];
        public double PixelSize;
        public int MechanicalShutter, ST4Port, IsCoolerCam, IsUSB3Host, IsUSB3Camera;
        public float ElecPerADU;
        public int BitDepth, IsTriggerCam;
        public byte[] Unused = new byte[16];
    }

    int ASIGetNumOfConnectedCameras();
    int ASIGetCameraProperty(CameraInfo info, int index);
    int ASIOpenCamera(int id);
    int ASIInitCamera(int id);
    int ASICloseCamera(int id);
    int ASISetROIFormat(int id, int w, int h, int bin, int imgType);
    int ASISetControlValue(int id, int ctrl, NativeLong value, int auto);
    int ASIGetControlValue(int id, int ctrl, NativeLongByReference value, IntByReference auto);
    int ASIStartExposure(int id, int isDark);
    int ASIStopExposure(int id);
    int ASIGetExpStatus(int id, IntByReference status);   // 0 idle, 1 en cours, 2 succès, 3 échec
    int ASIGetDataAfterExp(int id, Pointer buffer, NativeLong size);
}
