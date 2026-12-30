package dev.phasecore.os;

import com.sun.jna.Function;
import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.NativeLibrary;
import com.sun.jna.Pointer;

import java.nio.ByteBuffer;
import java.util.UUID;

/** Calls into the objects Windows hands out (COM), through the library the game itself ships. */
public final class Com {
    private static final int RELEASE = 2;
    private static final int MULTITHREADED = 0;

    /** A call Windows refused. */
    public static final class Refused extends RuntimeException {
        private Refused(String what, int code) {
            super(what + ": 0x" + Integer.toHexString(code));
        }
    }

    private Com() {
    }

    public static Function function(String library, String name) {
        return NativeLibrary.getInstance(library).getFunction(name, Function.ALT_CONVENTION);
    }

    /** Every thread that calls such objects says so once. */
    public static void enterThread() {
        function("ole32", "CoInitializeEx").invokeInt(new Object[]{Pointer.NULL, MULTITHREADED});
    }

    /** Calls the method at a place of the object's table and returns its code; negative ones are failures. */
    public static int call(Pointer object, int method, Object... arguments) {
        Pointer code = object.getPointer(0).getPointer((long) method * Native.POINTER_SIZE);
        Object[] all = new Object[arguments.length + 1];
        all[0] = object;
        System.arraycopy(arguments, 0, all, 1, arguments.length);
        return Function.getFunction(code, Function.ALT_CONVENTION).invokeInt(all);
    }

    public static void check(String what, int code) {
        if (code < 0) {
            throw new Refused(what, code);
        }
    }

    public static void release(Pointer object) {
        if (object != null) {
            call(object, RELEASE);
        }
    }

    /** An identifier in the layout Windows keeps it in. */
    public static Memory guid(String text) {
        UUID id = UUID.fromString(text);
        long high = id.getMostSignificantBits();
        Memory out = new Memory(16);
        out.setInt(0, (int) (high >>> 32));
        out.setShort(4, (short) (high >>> 16));
        out.setShort(6, (short) high);
        out.write(8, ByteBuffer.allocate(8).putLong(id.getLeastSignificantBits()).array(), 0, 8);
        return out;
    }

    public static String text(Pointer guid) {
        long high = (long) guid.getInt(0) << 32 | (guid.getShort(4) & 0xffffL) << 16 | guid.getShort(6) & 0xffffL;
        return new UUID(high, ByteBuffer.wrap(guid.getByteArray(8, 8)).getLong()).toString();
    }
}
