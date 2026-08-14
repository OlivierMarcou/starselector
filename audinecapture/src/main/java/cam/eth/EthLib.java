package cam.eth;

import com.sun.jna.*;

/**
 * Liaison JNA vers le driver EthernAude (CCD_Driver.so / CCD_Driver.dll).
 * Point d'entrée unique : AskForExecuteCCDCommand(TParamCCD* in, TParamCCD* out),
 * échange de chaînes "CLEF" ou "CLEF=VALEUR" (protocole du pack EthernAude, cf. AudeLA libethernaude).
 */
public interface EthLib extends Library {
    EthLib I = Native.load("CCD_Driver", EthLib.class);

    int MAXCOMMAND = 100;

    @Structure.FieldOrder({"NbreParam", "Param"})
    class TParamCCD extends Structure {
        public int NbreParam;
        public Pointer[] Param = new Pointer[MAXCOMMAND];
    }

    void AskForExecuteCCDCommand(TParamCCD in, TParamCCD out);

    /** libc : libère les chaînes allouées par le driver. */
    interface C extends Library {
        C I = Native.load(Platform.isWindows() ? "msvcrt" : "c", C.class);
        void free(Pointer p);
    }
}
