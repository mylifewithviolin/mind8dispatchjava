package mind8dispacher;

import java.nio.ByteOrder;
import java.util.Objects;

public class AccessPointer {
    private final byte[] data;
    private int index;
    private StackPointer stack;

    public AccessPointer(byte[] data, int index) {
        this.data = Objects.requireNonNull(data, "data");
        seek(index);
    }

    public int readUnsignedByte() {
        requireRange(index, 1);
        return readAt(index++);
    }

    public void writeByte(int value) {
        if (value < 0 || value > 0xFF) {
            throw new IllegalArgumentException("Byte value is outside 0..255: " + value);
        }
        requireRange(index, 1);
        writeAt(index++, value);
    }

    public int readUnsignedShort(ByteOrder byteOrder) {
        Objects.requireNonNull(byteOrder, "byteOrder");
        requireRange(index, Short.BYTES);
        int first = readAt(index);
        int second = readAt(index + 1);
        return byteOrder == ByteOrder.BIG_ENDIAN
                ? (first << 8) | second
                : (second << 8) | first;
    }

    public long readUnsignedInt(ByteOrder byteOrder) {
        Objects.requireNonNull(byteOrder, "byteOrder");
        requireRange(index, Integer.BYTES);
        long value = 0;
        if (byteOrder == ByteOrder.BIG_ENDIAN) {
            for (int offset = 0; offset < Integer.BYTES; offset++) {
                value = (value << Byte.SIZE) | readAt(index + offset);
            }
        } else {
            for (int offset = Integer.BYTES - 1; offset >= 0; offset--) {
                value = (value << Byte.SIZE) | readAt(index + offset);
            }
        }
        return value;
    }

    public long readUnsignedIntAt(int offset, ByteOrder byteOrder) {
        requireRange(offset, Integer.BYTES);
        int savedIndex = index;
        index = offset;
        try {
            return readUnsignedInt(byteOrder);
        } finally {
            index = savedIndex;
        }
    }

    public void writeUnsignedShort(int value, ByteOrder byteOrder) {
        Objects.requireNonNull(byteOrder, "byteOrder");
        if (value < 0 || value > 0xffff) {
            throw new IllegalArgumentException("Short value is outside 0..65535: " + value);
        }
        requireRange(index, Short.BYTES);
        if (byteOrder == ByteOrder.BIG_ENDIAN) {
            writeAt(index, value >>> 8);
            writeAt(index + 1, value);
        } else {
            writeAt(index, value);
            writeAt(index + 1, value >>> 8);
        }
    }

    public void writeUnsignedInt(long value, ByteOrder byteOrder) {
        Objects.requireNonNull(byteOrder, "byteOrder");
        if (value < 0 || value > 0xffff_ffffL) {
            throw new IllegalArgumentException("Int value is outside 0..4294967295: " + value);
        }
        requireRange(index, Integer.BYTES);
        for (int offset = 0; offset < Integer.BYTES; offset++) {
            int shift = (byteOrder == ByteOrder.BIG_ENDIAN ? Integer.BYTES - 1 - offset : offset)
                    * Byte.SIZE;
            writeAt(index + offset, (int) (value >>> shift));
        }
    }

    public void writeUnsignedLongPair(long first, long second, ByteOrder byteOrder) {
        writeUnsignedInt(first, byteOrder);
        int originalIndex = index;
        index = Math.addExact(index, Integer.BYTES);
        try {
            writeUnsignedInt(second, byteOrder);
        } finally {
            index = originalIndex;
        }
    }

    public void fill(int value, int length) {
        if (value < 0 || value > 0xff || length < 0) {
            throw new IllegalArgumentException("Invalid fill value or length");
        }
        requireRange(index, length);
        for (int offset = 0; offset < length; offset++) {
            writeAt(index + offset, value);
        }
    }

    public void seek(int offset) {
        if (offset < 0 || offset > data.length) {
            throw new IndexOutOfBoundsException("Invalid data byte offset: " + offset);
        }
        index = offset;
        stack = null;
    }

    void pointStack(StackPointer target, int address) {
        stack = Objects.requireNonNull(target, "target");
        index = address;
        requireRange(index, 1);
    }

    StackPointer stack() {
        return stack;
    }

    byte[] dataBytesAt(int offset, int length) {
        if (offset < 0 || length < 0 || offset > data.length - length) {
            throw new IndexOutOfBoundsException("Data access exceeds the available region at byte " + offset);
        }
        return java.util.Arrays.copyOfRange(data, offset, offset + length);
    }

    void writeDataBytesAt(int offset, byte[] bytes) {
        if (offset < 0 || offset > data.length - bytes.length) {
            throw new IndexOutOfBoundsException("Data access exceeds the available region at byte " + offset);
        }
        System.arraycopy(bytes, 0, data, offset, bytes.length);
    }

    public int position() {
        return index;
    }

    public int length() {
        return data.length;
    }

    private void requireRange(int offset, int length) {
        if (stack != null) {
            for (int i = 0; i < length; i++) {
                stack.readAddressByte(Math.addExact(offset, i));
            }
        } else if (offset < 0 || length < 0 || length > data.length - offset) {
            throw new IndexOutOfBoundsException("Data access exceeds the available region at byte " + offset);
        }
    }

    private int readAt(int offset) {
        return stack == null ? Byte.toUnsignedInt(data[offset]) : stack.readAddressByte(offset);
    }

    private void writeAt(int offset, int value) {
        if (stack == null) {
            data[offset] = (byte) value;
        } else {
            stack.writeAddressByte(offset, value);
        }
    }
}