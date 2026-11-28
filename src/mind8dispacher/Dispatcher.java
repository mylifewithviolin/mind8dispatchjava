package mind8dispacher;

import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.CharBuffer;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CoderResult;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Arrays;

public class Dispatcher {
    private static final int O_BINARY = 0x8000;
    private static final int O_TEXT = 0x4000;
    private static final int ADDRESS_MASK = 0x3fff_ffff;
    private static final int DATA_ADDRESS = 0x8000_0000;
    private static final int DATA_STACK_ADDRESS = 0x4000_0000;
    private static final int RETURN_STACK_ADDRESS = 0xc000_0000;
    private static final int DATA_STACK_MARGIN = 32;
    private MCodePointer mcodePointer;
    private LocTablePointer locTablePointer;
    private AccessPointer dataPointer;
    private StackPointer dataStackPointer;
    private StackPointer returnStackPointer;
    private CFunctionTable cFunctions;
    private ByteOrder mcodeByteOrder;
    private Path mcodePath;
    private McoLoader.McoInfo mcodeInfo;
    private final Map<Integer, Integer> fileModes = new HashMap<>();
    private ReferenceOutput referenceStdout;
    private ReferenceOutput referenceStderr;

    public static void main(String[] args) {
        int exitCode = run(args);
        if (exitCode != 0) {
            System.exit(exitCode);
        }
    }

    public static int run(String[] args) {
        Dispatcher dispatcher = new Dispatcher();
        int exitCode;
        try {
            dispatcher.setupForDispatch(args);
            dispatcher.setupFunctions();
            dispatcher.dispatch();
            exitCode = 0;
        } catch (ApplicationExit exit) {
            exitCode = exit.exitCode;
        } catch (IOException | RuntimeException error) {
            System.err.println("Mind8 dispatcher: " + error.getMessage());
            return 1;
        }
        try {
            dispatcher.finishReferenceOutput();
        } catch (IOException error) {
            System.err.println("Mind8 dispatcher: " + error.getMessage());
            return 1;
        }
        return exitCode;
    }

    private void setupForDispatch(String[] args) throws IOException {
        if (args.length > 0 && "--reference-output".equals(args[0])) {
            referenceStdout = new ReferenceOutput(System.out);
            referenceStderr = new ReferenceOutput(System.err);
            args = Arrays.copyOfRange(args, 1, args.length);
        }
        McoLoader.LoadedMco loaded = McoLoader.load(McoLoader.resolvePath(args));
        mcodePath = loaded.path();
        mcodeInfo = loaded.info();
        mcodeByteOrder = ByteOrder.nativeOrder();
        mcodePointer = new MCodePointer(loaded.mcode(), 0x70);
        locTablePointer = new LocTablePointer(loaded.locTable(), 0);
        dataPointer = new AccessPointer(new byte[(int) mcodeInfo.dataSize()], 0);
        dataStackPointer = new StackPointer(
                new byte[Math.addExact((int) mcodeInfo.dataStackSize(), DATA_STACK_MARGIN)],
                DATA_STACK_MARGIN, DATA_STACK_MARGIN);
        returnStackPointer = new StackPointer(new byte[(int) mcodeInfo.returnStackSize()], 0);
    }

    private void setupFunctions() {
        cFunctions = new CFunctionTable();
        cFunctions.register(0x0010, "zzEndExecute", this::endExecute);
        cFunctions.register(0x0011, "jikkou", this::execute);
        cFunctions.register(0x0012, "musyori", () -> { });
        cFunctions.register(0x0013, "emgcyExit", () -> requestApplicationExit(1));
        cFunctions.register(0x0014, "processOwari", this::processExit);
        cFunctions.register(0x0015, "stackKensa0", this::checkStack);
        cFunctions.register(0x0016, "stackReset", () -> requestResume(this));
        cFunctions.register(0x0017, "finish_dispatcher", Dispatcher::requestDispatchEnd);
        cFunctions.register(0x0018, "c_stack_data_no", Dispatcher::requestDispatchEnd);
        cFunctions.register(0x0019, "zzReserve1L", () -> returnStackPointer.moveSlots(-1));
        cFunctions.register(0x001a, "zzReserve2L", () -> returnStackPointer.moveSlots(-2));
        cFunctions.register(0x001b, "zzReserve3L", () -> returnStackPointer.moveSlots(-3));
        cFunctions.register(0x001c, "zzReserve4L", () -> returnStackPointer.moveSlots(-4));
        cFunctions.register(0x001d, "zzReserve5L", () -> returnStackPointer.moveSlots(-5));
        cFunctions.register(0x001e, "zzReserve6L", () -> returnStackPointer.moveSlots(-6));
        cFunctions.register(0x001f, "zzReserve", () ->
                returnStackPointer.moveSlots(-mcodePointer.readUnsignedWord(mcodeByteOrder)));
        cFunctions.register(0x0020, "zzExit1L", this::exitOneLevel);
        cFunctions.register(0x0021, "zzExit2L", () -> exitFrame(2));
        cFunctions.register(0x0022, "zzExit3L", () -> exitFrame(3));
        cFunctions.register(0x0023, "zzExit4L", () -> exitFrame(4));
        cFunctions.register(0x0024, "zzExit5L", () -> exitFrame(5));
        cFunctions.register(0x0025, "zzExit6L", () -> exitFrame(6));
        cFunctions.register(0x0026, "zzExit7L", () -> exitFrame(7));
        cFunctions.register(0x0027, "zzExit", () ->
                exitFrame(mcodePointer.readUnsignedWord(mcodeByteOrder)));
        cFunctions.register(0x002b, "zzNotIfExit", () -> {
            if (popInteger() != 0) {
                mcodePointer.readUnsignedWord(mcodeByteOrder);
            } else {
                exitFrame(mcodePointer.readUnsignedWord(mcodeByteOrder));
            }
        });
        cFunctions.register(0x002e, "zzJmpRelative", () ->
                mcodePointer.seek(Math.addExact(mcodePointer.position(),
                        mcodePointer.peekSignedWord(mcodeByteOrder))));
        cFunctions.register(0x002f, "zzJmpIndexed", this::jumpIndexed);
        cFunctions.register(0x0036, "zzPointVarAddr", this::pointVariable);
        cFunctions.register(0x0038, "zzPushVarAddrPlusSize", () -> {
            long address = mcodePointer.readUnsignedInt(mcodeByteOrder);
            long length = mcodePointer.readUnsignedInt(mcodeByteOrder);
            if (address > ADDRESS_MASK || length > Integer.MAX_VALUE) {
                throw new IndexOutOfBoundsException("Data address or length exceeds supported range");
            }
            dataStackPointer.pushInt32(DATA_ADDRESS | (int) address, mcodeByteOrder);
            dataStackPointer.pushInt32((int) length, mcodeByteOrder);
        });
        for (int number = 0x003a; number <= 0x0041; number++) {
            int wordOffset = number - 0x003a;
            cFunctions.register(number, "zzPointLocalAddr" + wordOffset + "W", () ->
                    dataPointer.pointStack(returnStackPointer, returnStackPointer.localAddress(wordOffset * 2)));
        }
        cFunctions.register(0x0042, "zzPointLocalAddr", () ->
                dataPointer.pointStack(returnStackPointer,
                        returnStackPointer.localAddress(mcodePointer.readUnsignedWord(mcodeByteOrder))));
        cFunctions.register(0x0043, "zzPushLocalAddrPlusSize", this::pushLocalAddressAndSize);
        cFunctions.register(0x0047, "zzPushDvar", () -> pushQuad((int) dataPointer.readUnsignedInt(mcodeByteOrder)));
        cFunctions.register(0x004d, "zzReadWvar", this::readWordVariable);
        cFunctions.register(0x004e, "zzReadDvar", this::readDoubleVariable);
        cFunctions.register(0x0052, "zzReadJvar", this::readStringVariable);
        cFunctions.register(0x0053, "zzReadBvarLocal", () -> readLocalVariable(1));
        cFunctions.register(0x0054, "zzReadWvarLocal", () -> readLocalVariable(2));
        cFunctions.register(0x0055, "zzReadDvarLocal", () -> readLocalVariable(4));
        cFunctions.register(0x0058, "zzReadSvarLocal", this::readLocalStringInfo);
        cFunctions.register(0x005c, "zzPopDvar", () -> {
            dataStackPointer.popInt32(mcodeByteOrder);
            dataPointer.writeUnsignedInt(Integer.toUnsignedLong(dataStackPointer.popInt32(mcodeByteOrder)),
                    mcodeByteOrder);
        });
        cFunctions.register(0x0063, "zzWriteBvar", this::writeByteVariable);
        cFunctions.register(0x0064, "zzWriteWvar", this::writeWordVariable);
        cFunctions.register(0x0065, "zzWriteDvar", this::writeDoubleVariable);
        cFunctions.register(0x0066, "zzWriteLvar", this::writeLongVariable);
        cFunctions.register(0x0067, "zzWriteQvar", this::writeQuadVariable);
        cFunctions.register(0x0068, "zzWriteSvar", this::writeStringVariable);
        cFunctions.register(0x0069, "zzWriteBvarLocal", () -> writeLocalVariable(1));
        cFunctions.register(0x006a, "zzWriteWvarLocal", () -> writeLocalVariable(2));
        cFunctions.register(0x006b, "zzWriteDvarLocal", () -> writeLocalVariable(4));
        cFunctions.register(0x006c, "zzWriteLvarLocal", () -> writeLocalPair(false));
        cFunctions.register(0x006d, "zzWriteQvarLocal", () -> writeLocalPair(true));
        cFunctions.register(0x006e, "zzWriteSvarLocal", () -> writeLocalPair(true));
        cFunctions.register(0x008f, "byteLoad", this::byteLoad);
        cFunctions.register(0x0070, "zzClearWvar", () -> dataPointer.writeUnsignedShort(0, mcodeByteOrder));
        cFunctions.register(0x0071, "zzClearDvar", () -> dataPointer.writeUnsignedInt(0, mcodeByteOrder));
        cFunctions.register(0x0074, "zzClearSvar", this::clearStringVariable);
        cFunctions.register(0x0078, "zzIncWvar", () ->
                dataPointer.writeUnsignedShort((dataPointer.readUnsignedShort(mcodeByteOrder) + 1) & 0xffff,
                        mcodeByteOrder));
        cFunctions.register(0x0079, "zzIncDvar", () ->
                dataPointer.writeUnsignedInt((dataPointer.readUnsignedInt(mcodeByteOrder) + 1) & 0xffff_ffffL,
                        mcodeByteOrder));
        cFunctions.register(0x007d, "zzDecDvar", () ->
                dataPointer.writeUnsignedInt((dataPointer.readUnsignedInt(mcodeByteOrder) - 1) & 0xffff_ffffL,
                        mcodeByteOrder));
        cFunctions.register(0x0080, "zzSetWvar", () -> dataPointer.writeUnsignedShort(1, mcodeByteOrder));
        cFunctions.register(0x0081, "zzSetDvar", () -> dataPointer.writeUnsignedInt(1, mcodeByteOrder));
        for (int number = 0x0095; number <= 0x009f; number++) {
            int value = number - 0x0095;
            cFunctions.register(number, "zz" + value, () -> pushQuad(value));
        }
        cFunctions.register(0x00a0, "zzWord", () -> pushQuad(mcodePointer.readUnsignedWord(mcodeByteOrder)));
        cFunctions.register(0x00a1, "zzMword", () ->
                pushQuad(0xffff_0000 | mcodePointer.readUnsignedWord(mcodeByteOrder)));
        cFunctions.register(0x00a2, "zzDouble", () ->
                pushQuad((int) mcodePointer.readUnsignedInt(mcodeByteOrder)));
        cFunctions.register(0x00a5, "zzSliteralEven", this::pushStringLiteral);
        cFunctions.register(0x00be, "mojiretuJyouhouBunkai", this::splitStringInfo);
        cFunctions.register(0x00bf, "mojiretuJyouhouGousei", this::composeStringInfo);
        cFunctions.register(0x00ec, "zzIf", this::ifBranch);
        cFunctions.register(0x00ed, "zzNotif", this::notIfBranch);
        cFunctions.register(0x00ee, "zzDO", this::doLoop);
        cFunctions.register(0x00ef, "zzLoop", this::loop);
        cFunctions.register(0x00f0, "zzBreakLoop", this::breakLoop);
        cFunctions.register(0x00f1, "kaisu", () -> pushQuad(returnStackPointer.peekInt32(0, mcodeByteOrder)));
        cFunctions.register(0x00fd, "zzKatu", () -> {
            int right = popInteger();
            int left = popInteger();
            pushQuad(left != 0 && right != 0 ? 1 : 0);
        });
        cFunctions.register(0x00fe, "zzMataha", () -> {
            int right = popInteger();
            int left = popInteger();
            pushQuad(left != 0 || right != 0 ? 1 : 0);
        });
        cFunctions.register(0x0100, "isFalse", () -> {
            int value = dataStackPointer.peekInt32(1, mcodeByteOrder);
            dataStackPointer.setInt32(1, value == 0 ? 1 : 0, mcodeByteOrder);
        });
        cFunctions.register(0x0101, "hitotuKuwae", () -> adjustStackValue(1));
        cFunctions.register(0x0102, "futatuKuwae", () -> adjustStackValue(2));
        cFunctions.register(0x0103, "hitotuHiki", () -> adjustStackValue(-1));
        cFunctions.register(0x0104, "futatuHiki", () -> adjustStackValue(-2));
        cFunctions.register(0x0105, "zzAddWimm", () ->
                adjustStackValue(mcodePointer.readUnsignedWord(mcodeByteOrder)));
        cFunctions.register(0x0106, "zzAddDimm", () ->
                adjustStackValue((int) mcodePointer.readUnsignedInt(mcodeByteOrder)));
        cFunctions.register(0x0107, "kuwae", () -> {
            dataStackPointer.popInt32(mcodeByteOrder);
            int value = dataStackPointer.popInt32(mcodeByteOrder);
            adjustStackValue(value);
        });
        cFunctions.register(0x0108, "zzSubWimm", () ->
                adjustStackValue(-mcodePointer.readUnsignedWord(mcodeByteOrder)));
        cFunctions.register(0x0109, "zzSubDimm", () ->
                adjustStackValue(-(int) mcodePointer.readUnsignedInt(mcodeByteOrder)));
        cFunctions.register(0x010a, "hiku", () -> {
            dataStackPointer.popInt32(mcodeByteOrder);
            int value = dataStackPointer.popInt32(mcodeByteOrder);
            adjustStackValue(-value);
        });
        cFunctions.register(0x010c, "waru", () -> {
            int divisor = popInteger();
            int dividend = dataStackPointer.peekInt32(1, mcodeByteOrder);
            dataStackPointer.setInt32(1, dividend / divisor, mcodeByteOrder);
        });
        cFunctions.register(0x010d, "amariToSyou", () -> {
            int divisor = popInteger();
            int dividend = popInteger();
            pushQuad(dividend % divisor);
            pushQuad(dividend / divisor);
        });
        cFunctions.register(0x0110, "tiisai", () -> {
            int right = popInteger();
            int left = popInteger();
            pushQuad(left < right ? 1 : 0);
        });
        cFunctions.register(0x0111, "ijyou", () -> {
            int right = popInteger();
            int left = popInteger();
            pushQuad(left >= right ? 1 : 0);
        });
        cFunctions.register(0x0112, "ookii", () -> {
            int right = popInteger();
            int left = popInteger();
            pushQuad(left > right ? 1 : 0);
        });
        cFunctions.register(0x0113, "ika", () -> {
            int right = popInteger();
            int left = popInteger();
            pushQuad(left <= right ? 1 : 0);
        });
        cFunctions.register(0x0114, "hitosii", () -> {
            int right = popInteger();
            int left = popInteger();
            pushQuad(left == right ? 1 : 0);
        });
        cFunctions.register(0x0115, "kotonaru", () -> {
            int right = popInteger();
            int left = popInteger();
            pushQuad(left != right ? 1 : 0);
        });
        cFunctions.register(0x011a, "fusu", () -> pushQuad(-popInteger()));
        cFunctions.register(0x011c, "fukusya", () -> {
            int high = dataStackPointer.peekInt32(0, mcodeByteOrder);
            int low = dataStackPointer.peekInt32(1, mcodeByteOrder);
            dataStackPointer.pushInt32(low, mcodeByteOrder);
            dataStackPointer.pushInt32(high, mcodeByteOrder);
        });
        cFunctions.register(0x011e, "koukan", this::swapValues);
        cFunctions.register(0x0121, "isFu", () -> {
            int value = dataStackPointer.peekInt32(1, mcodeByteOrder);
            dataStackPointer.setInt32(1, value < 0 ? 1 : 0, mcodeByteOrder);
        });
        cFunctions.register(0x0122, "sute", () -> dataStackPointer.moveSlots(2));
        cFunctions.register(0x0138, "zzAndWimm", () -> {
            int mask = mcodePointer.readUnsignedWord(mcodeByteOrder);
            dataStackPointer.setInt32(1, dataStackPointer.peekInt32(1, mcodeByteOrder) & mask, mcodeByteOrder);
        });
        cFunctions.register(0x0165, "zzWriteJvar", this::writeStringInstance);
        cFunctions.register(0x0161, "zzCtoS", this::characterToString);
        cFunctions.register(0x0160, "isNotKuretu", () -> {
            int length = dataStackPointer.popInt32(mcodeByteOrder);
            dataStackPointer.popInt32(mcodeByteOrder);
            pushQuad(length != 0 ? 1 : 0);
        });
        cFunctions.register(0x0169, "zzClearJvar", this::clearStringInstance);
        cFunctions.register(0x016a, "mojiretuJittaiWoSansyo", this::readStringInstance);
        cFunctions.register(0x0171, "chgDefaultStruct", this::changeDefaultStructure);
        cFunctions.register(0x0173, "tuikaYoyu", this::stringRemainingCapacity);
        cFunctions.register(0x0177, "itiMojiTuika", this::appendCharacter);
        cFunctions.register(0x017a, "itiMojiHigaTuikaForJinfo", this::prependCharacter);
        cFunctions.register(0x017b, "tuika", this::appendString);
        cFunctions.register(0x0182, "migiYoseForJinfo", this::alignStringRight);
        cFunctions.register(0x016e, "zzClearXvar", this::clearExtendedVariable);
        cFunctions.register(0x00c1, "zzHyouji", this::displayString);
        cFunctions.register(0x00d5, "zzPointDarray", this::pointDoubleArray);
        cFunctions.register(0x01d7, "itiBaitoKensaku", this::searchByte);
        cFunctions.register(0x01a5, "itiMojiMigiKiridasi", this::cutLastCharacter);
        cFunctions.register(0x01e9, "konoBaitoSu", () ->
                pushQuad(dataStackPointer.peekInt32(0, mcodeByteOrder)));
        cFunctions.register(0x0261, "c_mcodeFullFilename", this::pushMcodeFilename);
        cFunctions.register(0x0264, "get_Arg_c", this::pushArgumentCount);
        cFunctions.register(0x0268, "enable_ctrlC_signal", () -> { });
        cFunctions.register(0x026d, "outputDevice", this::outputDevice);
        cFunctions.register(0x0296, "c_O_BINARY", () -> pushQuad(0x8000));
        cFunctions.register(0x0297, "c_O_TEXT", () -> pushQuad(0x4000));
        cFunctions.register(0x0298, "c_setmode", this::setFileMode);
    }

    List<CFunctionTable.Difference> compareCFunctions(List<CFunctionTable.CEntry> cEntries) {
        if (cFunctions == null) {
            setupFunctions();
        }
        return cFunctions.compare(cEntries);
    }

    private void dispatch() {
        if (mcodePointer == null || locTablePointer == null || dataPointer == null
                || dataStackPointer == null || returnStackPointer == null || cFunctions == null
                || mcodeByteOrder == null) {
            throw new IllegalStateException("Dispatcher state is not initialized");
        }

        while (true) {
            int instructionOffset = mcodePointer.position();
            int instruction = mcodePointer.readUnsignedWord(mcodeByteOrder);
            try {
                if ((instruction & 0x8000) == 0) {
                    cFunctions.invoke(instruction);
                } else {
                    dispatchMindWord(instruction & 0x7FFF);
                }
            } catch (DispatchTransfer transfer) {
                switch (transfer.kind) {
                    case RESUME -> {
                        // The instruction pointer already points after the fetched call.
                    }
                    case DISPATCH_END -> {
                        return;
                    }
                    case APPLICATION_EXIT -> throw new ApplicationExit(transfer.exitCode);
                }
            } catch (RuntimeException error) {
                throw new IllegalStateException(String.format(
                        "M-code 0x%04X at byte 0x%X: %s", instruction, instructionOffset, error.getMessage()),
                        error);
            }
        }
    }

    private void dispatchMindWord(int locIndex) {
        returnStackPointer.pushInt32(mcodePointer.position(), mcodeByteOrder);
        mcodePointer.seek(locTablePointer.getWordOffset(locIndex, mcodeByteOrder));
    }

    private void jumpIndexed() {
        int locIndex = mcodePointer.peekUnsignedWord(mcodeByteOrder);
        mcodePointer.seek(locTablePointer.getWordOffset(locIndex, mcodeByteOrder));
    }

    private void pointVariable() {
        long offset = mcodePointer.readUnsignedInt(mcodeByteOrder);
        if (offset > Integer.MAX_VALUE) {
            throw new IllegalStateException("Data offset exceeds supported range: " + offset);
        }
        dataPointer.seek((int) offset);
    }

    private int localAddress(int offset) {
        int address = returnStackPointer.localAddress(offset);
        if (address > ADDRESS_MASK) {
            throw new IndexOutOfBoundsException("Local address exceeds supported range");
        }
        return RETURN_STACK_ADDRESS | address;
    }

    private void pushLocalAddressAndSize() {
        int offset = mcodePointer.readUnsignedWord(mcodeByteOrder);
        int size = mcodePointer.readUnsignedWord(mcodeByteOrder);
        dataStackPointer.pushInt32(localAddress(offset), mcodeByteOrder);
        dataStackPointer.pushInt32(size, mcodeByteOrder);
    }

    private static int addAddress(int address, int offset) {
        if (offset < 0 || (long) (address & ADDRESS_MASK) + offset > ADDRESS_MASK) {
            throw new IndexOutOfBoundsException(String.format(
                    "Address 0x%08X and length %d cross memory region", address, offset));
        }
        return (address & ~ADDRESS_MASK) | ((address & ADDRESS_MASK) + offset);
    }

    private byte[] readMemory(int address, int length) {
        addAddress(address, length);
        int position = address & ADDRESS_MASK;
        int region = address & ~ADDRESS_MASK;
        if (region == 0) {
            return mcodePointer.bytesAt(position, length);
        }
        if (region == DATA_ADDRESS) {
            return dataPointer.dataBytesAt(position, length);
        }
        StackPointer stack = region == DATA_STACK_ADDRESS ? dataStackPointer : returnStackPointer;
        byte[] bytes = new byte[length];
        for (int i = 0; i < length; i++) {
            bytes[i] = (byte) stack.readAddressByte(position + i);
        }
        return bytes;
    }

    private void writeMemory(int address, byte[] bytes) {
        addAddress(address, bytes.length);
        int position = address & ADDRESS_MASK;
        int region = address & ~ADDRESS_MASK;
        if (region == 0) {
            mcodePointer.writeBytesAt(position, bytes);
        } else if (region == DATA_ADDRESS) {
            dataPointer.writeDataBytesAt(position, bytes);
        } else {
            StackPointer stack = region == DATA_STACK_ADDRESS ? dataStackPointer : returnStackPointer;
            for (int i = 0; i < bytes.length; i++) {
                stack.readAddressByte(position + i);
            }
            for (int i = 0; i < bytes.length; i++) {
                stack.writeAddressByte(position + i, bytes[i]);
            }
        }
    }

    private int readMemoryValue(int address, int width) {
        byte[] bytes = readMemory(address, width);
        int value = 0;
        for (int i = 0; i < width; i++) {
            int shift = (mcodeByteOrder == ByteOrder.LITTLE_ENDIAN ? i : width - 1 - i) * 8;
            value |= Byte.toUnsignedInt(bytes[i]) << shift;
        }
        return value;
    }

    private void writeMemoryValue(int address, int width, int value) {
        byte[] bytes = new byte[width];
        for (int i = 0; i < width; i++) {
            int shift = (mcodeByteOrder == ByteOrder.LITTLE_ENDIAN ? i : width - 1 - i) * 8;
            bytes[i] = (byte) (value >>> shift);
        }
        writeMemory(address, bytes);
    }

    private void pointDoubleArray() {
        long offset = mcodePointer.readUnsignedInt(mcodeByteOrder);
        long elements = mcodePointer.readUnsignedInt(mcodeByteOrder);
        dataStackPointer.popInt32(mcodeByteOrder);
        long index = Integer.toUnsignedLong(dataStackPointer.popInt32(mcodeByteOrder));
        if (index == 0 || index > elements) {
            throw new IndexOutOfBoundsException("Array index " + index + " is outside 1.." + elements);
        }
        long address = Math.addExact(offset, Math.multiplyExact(index - 1, Integer.BYTES));
        if (address > Integer.MAX_VALUE) {
            throw new IndexOutOfBoundsException("Array address exceeds supported range: " + address);
        }
        dataPointer.seek((int) address);
    }

    private void writeByteVariable() {
        pointDataFromMcode();
        dataStackPointer.popInt32(mcodeByteOrder);
        dataPointer.writeByte(dataStackPointer.popInt32(mcodeByteOrder) & 0xff);
    }

    private void writeWordVariable() {
        pointDataFromMcode();
        dataStackPointer.popInt32(mcodeByteOrder);
        dataPointer.writeUnsignedShort(dataStackPointer.popInt32(mcodeByteOrder) & 0xffff, mcodeByteOrder);
    }

    private void writeDoubleVariable() {
        pointDataFromMcode();
        dataStackPointer.popInt32(mcodeByteOrder);
        dataPointer.writeUnsignedInt(Integer.toUnsignedLong(dataStackPointer.popInt32(mcodeByteOrder)),
                mcodeByteOrder);
    }

    private void writeLongVariable() {
        pointDataFromMcode();
        int low = dataStackPointer.popInt32(mcodeByteOrder);
        int high = dataStackPointer.popInt32(mcodeByteOrder);
        dataPointer.writeUnsignedLongPair(Integer.toUnsignedLong(high), Integer.toUnsignedLong(low),
                mcodeByteOrder);
    }

    private void writeQuadVariable() {
        pointDataFromMcode();
        int first = dataStackPointer.popInt32(mcodeByteOrder);
        int second = dataStackPointer.popInt32(mcodeByteOrder);
        dataPointer.writeUnsignedLongPair(Integer.toUnsignedLong(first), Integer.toUnsignedLong(second),
                mcodeByteOrder);
    }

    private void writeStringVariable() {
        pointDataFromMcode();
        int count = dataStackPointer.popInt32(mcodeByteOrder);
        int address = dataStackPointer.popInt32(mcodeByteOrder);
        dataPointer.writeUnsignedLongPair(Integer.toUnsignedLong(count), Integer.toUnsignedLong(address),
                mcodeByteOrder);
    }

    private void writeLocalVariable(int width) {
        int address = localAddress(mcodePointer.readUnsignedWord(mcodeByteOrder));
        dataStackPointer.popInt32(mcodeByteOrder);
        writeMemoryValue(address, width, dataStackPointer.popInt32(mcodeByteOrder));
    }

    private void writeLocalPair(boolean topFirst) {
        int address = localAddress(mcodePointer.readUnsignedWord(mcodeByteOrder));
        int top = dataStackPointer.popInt32(mcodeByteOrder);
        int next = dataStackPointer.popInt32(mcodeByteOrder);
        writeMemoryValue(address, 4, topFirst ? top : next);
        writeMemoryValue(addAddress(address, 4), 4, topFirst ? next : top);
    }

    private void pointDataFromMcode() {
        long offset = mcodePointer.readUnsignedInt(mcodeByteOrder);
        if (offset > Integer.MAX_VALUE) {
            throw new IllegalStateException("Data offset exceeds supported range: " + offset);
        }
        dataPointer.seek((int) offset);
    }

    private void readWordVariable() {
        pointDataFromMcode();
        pushQuad(dataPointer.readUnsignedShort(mcodeByteOrder));
    }

    private void readDoubleVariable() {
        pointDataFromMcode();
        pushQuad((int) dataPointer.readUnsignedInt(mcodeByteOrder));
    }

    private void readStringVariable() {
        pointDataFromMcode();
        int start = dataPointer.position();
        long length = dataPointer.readUnsignedIntAt(start, mcodeByteOrder);
        long margin = dataPointer.readUnsignedIntAt(Math.addExact(start, Integer.BYTES), mcodeByteOrder);
        long address = Math.addExact(Math.addExact(start, 2L * Integer.BYTES), margin);
        if (length > Integer.MAX_VALUE || address > Integer.MAX_VALUE) {
            throw new IllegalStateException("String variable metadata exceeds supported range");
        }
        dataStackPointer.pushInt32(DATA_ADDRESS | (int) address, mcodeByteOrder);
        dataStackPointer.pushInt32((int) length, mcodeByteOrder);
    }

    private void readLocalVariable(int width) {
        int address = localAddress(mcodePointer.readUnsignedWord(mcodeByteOrder));
        pushQuad(readMemoryValue(address, width));
    }

    private void readLocalStringInfo() {
        int address = localAddress(mcodePointer.readUnsignedWord(mcodeByteOrder));
        dataStackPointer.pushInt32(readMemoryValue(addAddress(address, 4), 4), mcodeByteOrder);
        dataStackPointer.pushInt32(readMemoryValue(address, 4), mcodeByteOrder);
    }

    private void endExecute() {
        returnStackPointer.popInt32(mcodeByteOrder);
        mcodePointer.seek(returnStackPointer.popInt32(mcodeByteOrder));
    }

    private void execute() {
        returnStackPointer.pushInt32(mcodePointer.position(), mcodeByteOrder);
        returnStackPointer.pushInt32(0x0010, mcodeByteOrder);
    }

    private void exitOneLevel() {
        mcodePointer.seek(returnStackPointer.popInt32(mcodeByteOrder));
    }

    private void exitFrame(int localSlots) {
        int returnAddress = returnStackPointer.peekInt32(localSlots - 1, mcodeByteOrder);
        returnStackPointer.moveSlots(localSlots);
        mcodePointer.seek(returnAddress);
    }

    private void processExit() {
        dataStackPointer.popInt32(mcodeByteOrder);
        requestApplicationExit(dataStackPointer.popInt32(mcodeByteOrder));
    }

    private void checkStack() {
        if (dataStackPointer.isAtInitialPosition()) {
            dataStackPointer.pushInt32(1, mcodeByteOrder);
            dataStackPointer.pushInt32(0, mcodeByteOrder);
        } else {
            dataStackPointer.pushInt32(0, mcodeByteOrder);
            dataStackPointer.pushInt32(0, mcodeByteOrder);
        }
    }

    private void clearStringVariable() {
        dataPointer.writeUnsignedLongPair(0, 0, mcodeByteOrder);
    }

    private void clearExtendedVariable() {
        long length = mcodePointer.readUnsignedInt(mcodeByteOrder);
        if (length > Integer.MAX_VALUE) {
            throw new IllegalStateException("Variable length exceeds supported range: " + length);
        }
        dataPointer.fill(0x20, (int) length);
    }

    private void pushQuad(int value) {
        dataStackPointer.pushInt32(value, mcodeByteOrder);
        dataStackPointer.pushInt32(0, mcodeByteOrder);
    }

    private int popInteger() {
        dataStackPointer.popInt32(mcodeByteOrder);
        return dataStackPointer.popInt32(mcodeByteOrder);
    }

    private void pushStringLiteral() {
        int length = mcodePointer.readUnsignedWord(mcodeByteOrder);
        dataStackPointer.pushInt32(mcodePointer.position(), mcodeByteOrder);
        dataStackPointer.pushInt32(length, mcodeByteOrder);
        mcodePointer.seek(Math.addExact(mcodePointer.position(), length));
    }

    private void splitStringInfo() {
        int length = dataStackPointer.popInt32(mcodeByteOrder);
        int address = dataStackPointer.popInt32(mcodeByteOrder);
        pushQuad(address);
        pushQuad(length);
    }

    private void composeStringInfo() {
        dataStackPointer.popInt32(mcodeByteOrder);
        int length = dataStackPointer.popInt32(mcodeByteOrder);
        dataStackPointer.setInt32(0, length, mcodeByteOrder);
    }

    private void swapValues() {
        int secondHigh = dataStackPointer.popInt32(mcodeByteOrder);
        int secondLow = dataStackPointer.popInt32(mcodeByteOrder);
        int firstHigh = dataStackPointer.popInt32(mcodeByteOrder);
        int firstLow = dataStackPointer.popInt32(mcodeByteOrder);
        dataStackPointer.pushInt32(secondLow, mcodeByteOrder);
        dataStackPointer.pushInt32(secondHigh, mcodeByteOrder);
        dataStackPointer.pushInt32(firstLow, mcodeByteOrder);
        dataStackPointer.pushInt32(firstHigh, mcodeByteOrder);
    }

    private void byteLoad() {
        int address = dataStackPointer.peekInt32(1, mcodeByteOrder);
        dataStackPointer.setInt32(1, readMemoryValue(address, 1), mcodeByteOrder);
    }

    private void characterToString() {
        int character = dataStackPointer.peekInt32(1, mcodeByteOrder) & 0xffff;
        int length = character > 255 ? 2 : 1;
        if (length == 2) {
            dataStackPointer.setInt32(1, ((character << 8) | (character >>> 8)) & 0xffff, mcodeByteOrder);
        }
        int position = dataStackPointer.localAddress(4);
        dataStackPointer.pushInt32(DATA_STACK_ADDRESS | position, mcodeByteOrder);
        dataStackPointer.pushInt32(length, mcodeByteOrder);
    }

    private void changeDefaultStructure() {
        int capacity = dataStackPointer.popInt32(mcodeByteOrder);
        int address = dataStackPointer.popInt32(mcodeByteOrder);
        if (dataStackPointer.peekInt32(1, mcodeByteOrder) == 0) {
            dataStackPointer.setInt32(1, address, mcodeByteOrder);
            dataStackPointer.setInt32(0, capacity, mcodeByteOrder);
        }
    }

    private void searchByte() {
        dataStackPointer.popInt32(mcodeByteOrder);
        int needle = dataStackPointer.popInt32(mcodeByteOrder) & 0xff;
        int length = dataStackPointer.popInt32(mcodeByteOrder);
        int address = dataStackPointer.popInt32(mcodeByteOrder);
        int found = 0;
        for (int i = 0; i < length; i++) {
            if (readMemoryValue(addAddress(address, i), 1) == needle) {
                found = i + 1;
                break;
            }
        }
        pushQuad(found);
    }

    private void writeStringInstance() {
        long offset = mcodePointer.readUnsignedInt(mcodeByteOrder);
        long capacity = mcodePointer.readUnsignedInt(mcodeByteOrder);
        if (offset > ADDRESS_MASK || capacity > Integer.MAX_VALUE) {
            throw new IndexOutOfBoundsException("String address or capacity exceeds supported range");
        }
        int length = dataStackPointer.popInt32(mcodeByteOrder);
        int source = dataStackPointer.popInt32(mcodeByteOrder);
        byte[] content = readMemory(source, length);
        int fitted = fittingStringLength(content, (int) capacity);
        int address = DATA_ADDRESS | (int) offset;
        writeMemory(addAddress(address, 8), Arrays.copyOf(content, fitted));
        writeMemoryValue(address, 4, fitted);
        writeMemoryValue(addAddress(address, 4), 4, 0);
    }

    private int accessAddress() {
        int region = dataPointer.stack() == null ? DATA_ADDRESS
                : dataPointer.stack() == dataStackPointer ? DATA_STACK_ADDRESS : RETURN_STACK_ADDRESS;
        int position = dataPointer.position();
        if (position < 0 || position > ADDRESS_MASK) {
            throw new IndexOutOfBoundsException("Access address exceeds supported range");
        }
        return region | position;
    }

    private int stringInfoAddress() {
        return (int) dataPointer.readUnsignedIntAt(Math.addExact(dataPointer.position(), 4), mcodeByteOrder);
    }

    private int stringInfoCapacity() {
        long capacity = dataPointer.readUnsignedInt(mcodeByteOrder);
        if (capacity > Integer.MAX_VALUE) {
            throw new IndexOutOfBoundsException("String capacity exceeds supported range");
        }
        return (int) capacity;
    }

    private int remainingCapacity(int address, int capacity) {
        int length = readMemoryValue(address, 4);
        int margin = readMemoryValue(addAddress(address, 4), 4);
        if (length < 0 || margin < 0 || (long) length + margin > capacity) {
            throw new IndexOutOfBoundsException("Invalid string instance length or margin");
        }
        return capacity - length - margin;
    }

    private static boolean isLeadByte(int value) {
        return (value >= 0x81 && value <= 0x9f) || value >= 0xe0;
    }

    private static int fittingStringLength(byte[] bytes, int capacity) {
        int index = 0;
        int fitted = 0;
        while (index < bytes.length) {
            int width = isLeadByte(Byte.toUnsignedInt(bytes[index])) && index + 1 < bytes.length ? 2 : 1;
            if (index + width > capacity) {
                break;
            }
            index += width;
            fitted = index;
        }
        return fitted;
    }

    private void clearStringInstance() {
        dataStackPointer.popInt32(mcodeByteOrder);
        int address = dataStackPointer.popInt32(mcodeByteOrder);
        writeMemoryValue(address, 4, 0);
        writeMemoryValue(addAddress(address, 4), 4, 0);
    }

    private void readStringInstance() {
        dataStackPointer.popInt32(mcodeByteOrder);
        int address = dataStackPointer.popInt32(mcodeByteOrder);
        int length = readMemoryValue(address, 4);
        int margin = readMemoryValue(addAddress(address, 4), 4);
        dataStackPointer.pushInt32(addAddress(address, Math.addExact(8, margin)), mcodeByteOrder);
        dataStackPointer.pushInt32(length, mcodeByteOrder);
    }

    private void stringRemainingCapacity() {
        long capacity = mcodePointer.readUnsignedInt(mcodeByteOrder);
        if (capacity > Integer.MAX_VALUE) {
            throw new IndexOutOfBoundsException("String capacity exceeds supported range");
        }
        pushQuad(remainingCapacity(accessAddress(), (int) capacity));
    }

    private byte[] popCharacter() {
        dataStackPointer.popInt32(mcodeByteOrder);
        int character = dataStackPointer.popInt32(mcodeByteOrder) & 0xffff;
        return character > 255 ? new byte[] { (byte) (character >>> 8), (byte) character }
                : new byte[] { (byte) character };
    }

    private void appendCharacter() {
        long capacity = mcodePointer.readUnsignedInt(mcodeByteOrder);
        if (capacity > Integer.MAX_VALUE) {
            throw new IndexOutOfBoundsException("String capacity exceeds supported range");
        }
        int address = accessAddress();
        byte[] bytes = popCharacter();
        int available = remainingCapacity(address, (int) capacity);
        if (available >= bytes.length) {
            int length = readMemoryValue(address, 4);
            int margin = readMemoryValue(addAddress(address, 4), 4);
            writeMemory(addAddress(address, Math.addExact(8, Math.addExact(margin, length))), bytes);
            writeMemoryValue(address, 4, Math.addExact(length, bytes.length));
        }
    }

    private void prependCharacter() {
        int address = stringInfoAddress();
        byte[] bytes = popCharacter();
        int margin = readMemoryValue(addAddress(address, 4), 4);
        int length = readMemoryValue(address, 4);
        if (margin < 0 || length < 0) {
            throw new IndexOutOfBoundsException("Invalid string instance length or margin");
        }
        if (margin >= bytes.length) {
            int nextMargin = margin - bytes.length;
            writeMemory(addAddress(address, Math.addExact(8, nextMargin)), bytes);
            writeMemoryValue(address, 4, Math.addExact(length, bytes.length));
            writeMemoryValue(addAddress(address, 4), 4, nextMargin);
        }
    }

    private void appendString() {
        long capacity = mcodePointer.readUnsignedInt(mcodeByteOrder);
        if (capacity > Integer.MAX_VALUE) {
            throw new IndexOutOfBoundsException("String capacity exceeds supported range");
        }
        int address = accessAddress();
        int length = dataStackPointer.popInt32(mcodeByteOrder);
        int source = dataStackPointer.popInt32(mcodeByteOrder);
        byte[] bytes = readMemory(source, length);
        int fitted = fittingStringLength(bytes, remainingCapacity(address, (int) capacity));
        int current = readMemoryValue(address, 4);
        int margin = readMemoryValue(addAddress(address, 4), 4);
        writeMemory(addAddress(address, Math.addExact(8, Math.addExact(current, margin))),
                Arrays.copyOf(bytes, fitted));
        writeMemoryValue(address, 4, Math.addExact(current, fitted));
    }

    private void alignStringRight() {
        int address = stringInfoAddress();
        int capacity = stringInfoCapacity();
        int length = readMemoryValue(address, 4);
        int margin = readMemoryValue(addAddress(address, 4), 4);
        int shift = remainingCapacity(address, capacity);
        byte[] bytes = readMemory(addAddress(address, Math.addExact(8, margin)), length);
        writeMemory(addAddress(address, Math.addExact(8, Math.addExact(margin, shift))), bytes);
        writeMemoryValue(addAddress(address, 4), 4, Math.addExact(margin, shift));
    }

    private void cutLastCharacter() {
        int infoAddress = accessAddress();
        int length = readMemoryValue(infoAddress, 4);
        int address = readMemoryValue(addAddress(infoAddress, 4), 4);
        byte[] bytes = readMemory(address, length);
        int start = 0;
        int previous = 0;
        while (start < bytes.length) {
            previous = start;
            start += isLeadByte(Byte.toUnsignedInt(bytes[start])) && start + 1 < bytes.length ? 2 : 1;
        }
        int character = 0;
        if (bytes.length > 0) {
            character = Byte.toUnsignedInt(bytes[previous]);
            if (bytes.length - previous == 2) {
                character = (character << 8) | Byte.toUnsignedInt(bytes[previous + 1]);
            }
            writeMemoryValue(infoAddress, 4, previous);
        }
        pushQuad(character);
    }

    private void setFileMode() {
        dataStackPointer.popInt32(mcodeByteOrder);
        int mode = dataStackPointer.popInt32(mcodeByteOrder);
        dataStackPointer.popInt32(mcodeByteOrder);
        int fileHandle = dataStackPointer.popInt32(mcodeByteOrder);
        if (fileHandle < 0 || fileHandle > 2) {
            throw new IllegalStateException("Unsupported C file handle for setmode: "
                    + fileHandle + " (mode " + mode + ")");
        }
        if (mode != O_BINARY && mode != O_TEXT) {
            throw new IllegalStateException("Unsupported C file mode: " + mode);
        }
        fileModes.put(fileHandle, mode);
    }

    static byte[] translateTextNewlines(byte[] bytes) {
        int extra = 0;
        for (int index = 0; index < bytes.length; index++) {
            if (bytes[index] == '\n' && (index == 0 || bytes[index - 1] != '\r')) {
                extra++;
            }
        }
        if (extra == 0) {
            return bytes;
        }
        byte[] translated = new byte[bytes.length + extra];
        int target = 0;
        for (int index = 0; index < bytes.length; index++) {
            if (bytes[index] == '\n' && (index == 0 || bytes[index - 1] != '\r')) {
                translated[target++] = '\r';
            }
            translated[target++] = bytes[index];
        }
        return translated;
    }

    private void adjustStackValue(int adjustment) {
        int value = dataStackPointer.peekInt32(1, mcodeByteOrder);
        dataStackPointer.setInt32(1, value + adjustment, mcodeByteOrder);
    }

    private void ifBranch() {
        dataStackPointer.popInt32(mcodeByteOrder);
        if (dataStackPointer.popInt32(mcodeByteOrder) >= 1) {
            mcodePointer.seek(Math.addExact(mcodePointer.position(), Short.BYTES));
        } else {
            mcodePointer.seek(Math.addExact(mcodePointer.position(),
                    mcodePointer.peekSignedWord(mcodeByteOrder)));
        }
    }

    private void notIfBranch() {
        dataStackPointer.popInt32(mcodeByteOrder);
        if (dataStackPointer.popInt32(mcodeByteOrder) >= 1) {
            mcodePointer.seek(Math.addExact(mcodePointer.position(),
                    mcodePointer.peekSignedWord(mcodeByteOrder)));
        } else {
            mcodePointer.seek(Math.addExact(mcodePointer.position(), Short.BYTES));
        }
    }

    private void doLoop() {
        dataStackPointer.popInt32(mcodeByteOrder);
        int count = dataStackPointer.popInt32(mcodeByteOrder);
        if (count == 0) {
            mcodePointer.seek(Math.addExact(mcodePointer.position(),
                    mcodePointer.peekSignedWord(mcodeByteOrder)));
        } else {
            returnStackPointer.pushInt32(count, mcodeByteOrder);
            returnStackPointer.pushInt32(1, mcodeByteOrder);
            mcodePointer.seek(Math.addExact(mcodePointer.position(), Short.BYTES));
        }
    }

    private void loop() {
        int count = returnStackPointer.peekInt32(0, mcodeByteOrder);
        int limit = returnStackPointer.peekInt32(1, mcodeByteOrder);
        if (Integer.compareUnsigned(count, limit) >= 0) {
            returnStackPointer.moveSlots(2);
            mcodePointer.seek(Math.addExact(mcodePointer.position(), Short.BYTES));
        } else {
            returnStackPointer.setInt32(0, count + 1, mcodeByteOrder);
            mcodePointer.seek(Math.addExact(mcodePointer.position(),
                    mcodePointer.peekSignedWord(mcodeByteOrder)));
        }
    }

    private void breakLoop() {
        returnStackPointer.moveSlots(2);
        mcodePointer.seek(Math.addExact(mcodePointer.position(),
                mcodePointer.peekSignedWord(mcodeByteOrder)));
    }

    private void displayString() {
        int length = dataStackPointer.popInt32(mcodeByteOrder);
        int offset = dataStackPointer.popInt32(mcodeByteOrder);
        byte[] bytes = readMemory(offset, length);
        if (referenceStdout != null) {
            try {
                referenceStdout.write(bytes, false);
            } catch (IOException exception) {
                throw new IllegalStateException("Failed to write reference output", exception);
            }
        } else {
            System.out.print(decodeString(bytes));
        }
    }

    private void outputDevice() {
        dataStackPointer.popInt32(mcodeByteOrder);
        int fileHandle = dataStackPointer.popInt32(mcodeByteOrder);
        int length = dataStackPointer.popInt32(mcodeByteOrder);
        int offset = dataStackPointer.popInt32(mcodeByteOrder);
        byte[] bytes = readMemory(offset, length);
        OutputStream output = switch (fileHandle) {
            case 1 -> System.out;
            case 2 -> System.err;
            default -> throw new IllegalStateException(
                    "Unsupported C output file handle: " + fileHandle);
        };
        try {
            if (referenceStdout != null) {
                (fileHandle == 1 ? referenceStdout : referenceStderr).write(bytes, false);
            } else {
                if (fileModes.getOrDefault(fileHandle, O_TEXT) == O_TEXT) {
                    bytes = translateTextNewlines(bytes);
                }
                output.write(bytes);
                output.flush();
                if (output instanceof PrintStream stream && stream.checkError()) {
                    throw new IOException("Standard stream reported a write error");
                }
            }
        } catch (IOException exception) {
            throw new IllegalStateException("Failed to write C output for file handle " + fileHandle, exception);
        }
    }

    private void pushMcodeFilename() {
        byte[] filename = (mcodePath.getFileName().toString() + '\0').getBytes(Charset.forName("Shift_JIS"));
        int offset = mcodePointer.length();
        mcodePointer.appendBytes(filename);
        dataStackPointer.pushInt32(offset, mcodeByteOrder);
        dataStackPointer.pushInt32(0, mcodeByteOrder);
    }

    private void pushArgumentCount() {
        dataStackPointer.pushInt32(2, mcodeByteOrder);
        dataStackPointer.pushInt32(0, mcodeByteOrder);
    }

    private static String decodeString(byte[] bytes) {
        try {
            return Charset.forName("Shift_JIS").newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString();
        } catch (java.nio.charset.CharacterCodingException exception) {
            return new String(bytes, StandardCharsets.ISO_8859_1);
        }
    }

    private void finishReferenceOutput() throws IOException {
        if (referenceStdout != null) {
            referenceStdout.write(new byte[0], true);
            referenceStderr.write(new byte[0], true);
        }
    }

    static final class ReferenceOutput {
        private final PrintStream output;
        private final CharsetDecoder decoder = Charset.forName("Shift_JIS").newDecoder();
        private byte[] pending = new byte[0];
        private boolean pendingCr;

        ReferenceOutput(PrintStream output) {
            this.output = output;
        }

        void write(byte[] bytes, boolean end) throws IOException {
            byte[] inputBytes = Arrays.copyOf(pending, Math.addExact(pending.length, bytes.length));
            System.arraycopy(bytes, 0, inputBytes, pending.length, bytes.length);
            ByteBuffer input = ByteBuffer.wrap(inputBytes);
            CharBuffer chars = CharBuffer.allocate(inputBytes.length + 1);
            CoderResult result = decoder.decode(input, chars, end);
            if (result.isError()) {
                result.throwException();
            }
            if (result.isOverflow()) {
                throw new IOException("Reference output decoder overflow");
            }
            pending = new byte[input.remaining()];
            input.get(pending);
            if (end) {
                result = decoder.flush(chars);
                if (result.isError()) {
                    result.throwException();
                }
                if (result.isOverflow()) {
                    throw new IOException("Reference output decoder flush overflow");
                }
            }
            chars.flip();
            StringBuilder normalized = new StringBuilder();
            while (chars.hasRemaining()) {
                char character = chars.get();
                if (pendingCr) {
                    normalized.append(character == '\n' ? '\n' : '\r');
                    pendingCr = false;
                    if (character == '\n') {
                        continue;
                    }
                }
                if (character == '\r') {
                    pendingCr = true;
                } else {
                    normalized.append(character);
                }
            }
            if (end && pendingCr) {
                normalized.append('\r');
                pendingCr = false;
            }
            output.write(normalized.toString().getBytes(StandardCharsets.UTF_8));
            output.flush();
            if (output.checkError()) {
                throw new IOException("Reference output stream reported a write error");
            }
        }
    }

    static void requestResume(Dispatcher dispatcher) {
        dispatcher.requireStacks();
        dispatcher.dataStackPointer.reset();
        dispatcher.returnStackPointer.reset();
        throw new DispatchTransfer(TransferKind.RESUME, 0);
    }

    static void requestDispatchEnd() {
        throw new DispatchTransfer(TransferKind.DISPATCH_END, 0);
    }

    static void requestApplicationExit(int exitCode) {
        throw new DispatchTransfer(TransferKind.APPLICATION_EXIT, exitCode);
    }

    private void requireStacks() {
        if (dataStackPointer == null || returnStackPointer == null) {
            throw new IllegalStateException("Cannot resume before both stacks are initialized");
        }

    }

    private enum TransferKind {
        RESUME,
        DISPATCH_END,
        APPLICATION_EXIT
    }

    private static final class DispatchTransfer extends RuntimeException {
        private final TransferKind kind;
        private final int exitCode;

        private DispatchTransfer(TransferKind kind, int exitCode) {
            super(null, null, false, false);
            this.kind = kind;
            this.exitCode = exitCode;
        }
    }

    private static final class ApplicationExit extends RuntimeException {
        private final int exitCode;

        private ApplicationExit(int exitCode) {
            super(null, null, false, false);
            this.exitCode = exitCode;
        }
    }
}