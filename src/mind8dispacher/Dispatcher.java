package mind8dispacher;

import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.CharBuffer;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CoderResult;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Arrays;
import java.util.function.BiPredicate;
import java.util.function.DoubleBinaryOperator;
import java.util.function.DoubleUnaryOperator;
import java.util.function.IntBinaryOperator;
import java.util.function.IntUnaryOperator;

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
    private int searchRemainderAddress;
    private int searchRemainderLength;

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
        cFunctions.register(0x0028, "zzIfExit", () -> conditionalExit(true, null));
        cFunctions.register(0x0029, "zzIf0Exit", () -> conditionalExit(true, 0));
        cFunctions.register(0x002a, "zzIf1Exit", () -> conditionalExit(true, 1));
        cFunctions.register(0x002b, "zzNotIfExit", () -> conditionalExit(false, null));
        cFunctions.register(0x002c, "zzNotIf0Exit", () -> conditionalExit(false, 0));
        cFunctions.register(0x002d, "zzNotIf1Exit", () -> conditionalExit(false, 1));
        cFunctions.register(0x002e, "zzJmpRelative", () ->
                mcodePointer.seek(Math.addExact(mcodePointer.position(),
                        mcodePointer.peekSignedWord(mcodeByteOrder))));
        cFunctions.register(0x002f, "zzJmpIndexed", this::jumpIndexed);
        cFunctions.register(0x0033, "zzPushPointer", () -> pushQuad(accessAddress()));
        cFunctions.register(0x0034, "zzPushPointerPlusSize", () -> {
            int size = (int) mcodePointer.readUnsignedInt(mcodeByteOrder);
            dataStackPointer.pushInt32(accessAddress(), mcodeByteOrder);
            dataStackPointer.pushInt32(size, mcodeByteOrder);
        });
        cFunctions.register(0x0035, "addressWoEru", () -> dataStackPointer.setInt32(0, 0, mcodeByteOrder));
        cFunctions.register(0x0036, "zzPointVarAddr", this::pointVariable);
        cFunctions.register(0x0037, "zzPointCodeAddr", () ->
                dataPointer.pointMcode(mcodePointer, readAddressOffset()));
        cFunctions.register(0x0038, "zzPushVarAddrPlusSize", () -> {
            long address = mcodePointer.readUnsignedInt(mcodeByteOrder);
            long length = mcodePointer.readUnsignedInt(mcodeByteOrder);
            if (address > ADDRESS_MASK || length > Integer.MAX_VALUE) {
                throw new IndexOutOfBoundsException("Data address or length exceeds supported range");
            }
            dataStackPointer.pushInt32(DATA_ADDRESS | (int) address, mcodeByteOrder);
            dataStackPointer.pushInt32((int) length, mcodeByteOrder);
        });
        cFunctions.register(0x0039, "zzPushMcodeAddrPlusSize", () -> {
            int address = readAddressOffset();
            int size = (int) mcodePointer.readUnsignedInt(mcodeByteOrder);
            dataStackPointer.pushInt32(address, mcodeByteOrder);
            dataStackPointer.pushInt32(size, mcodeByteOrder);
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
        cFunctions.registerAlias(0x0044, "zzPushLocalAddrPlusSize", 0x0043);
        cFunctions.register(0x0045, "zzPushBvar", () -> pushQuad(dataPointer.peekUnsignedByte()));
        cFunctions.register(0x0046, "zzPushWvar", () -> pushQuad(dataPointer.readUnsignedShort(mcodeByteOrder)));
        cFunctions.register(0x0047, "zzPushDvar", () -> pushQuad((int) dataPointer.readUnsignedInt(mcodeByteOrder)));
        cFunctions.register(0x0048, "zzPushLvar", () -> readDataPair(accessAddress(), false));
        cFunctions.register(0x0049, "zzPushQvar", () -> readDataPair(accessAddress(), true));
        cFunctions.register(0x004a, "zzPushSvar", () -> readDataPair(accessAddress(), true));
        cFunctions.register(0x004b, "zzPushJvar", () -> {
            readStringVariable(accessAddress());
            dataPointer.advance(2 * Integer.BYTES);
        });
        cFunctions.register(0x004c, "zzReadBvar", () -> readDataVariable(1));
        cFunctions.register(0x004d, "zzReadWvar", () -> readDataVariable(2));
        cFunctions.register(0x004e, "zzReadDvar", () -> readDataVariable(4));
        cFunctions.register(0x004f, "zzReadLvar", () -> readDataPair(readDataAddressFromMcode(), false));
        cFunctions.register(0x0050, "zzReadQvar", () -> readDataPair(readDataAddressFromMcode(), true));
        cFunctions.register(0x0051, "zzReadSvar", () -> readDataPair(readDataAddressFromMcode(), true));
        cFunctions.register(0x0052, "zzReadJvar", () -> readStringVariable(readDataAddressFromMcode()));
        cFunctions.register(0x0053, "zzReadBvarLocal", () -> readLocalVariable(1));
        cFunctions.register(0x0054, "zzReadWvarLocal", () -> readLocalVariable(2));
        cFunctions.register(0x0055, "zzReadDvarLocal", () -> readLocalVariable(4));
        cFunctions.register(0x0056, "zzReadLvarLocal", () -> readDataPair(readLocalAddressFromMcode(), false));
        cFunctions.register(0x0057, "zzReadQvarLocal", () -> readDataPair(readLocalAddressFromMcode(), true));
        cFunctions.register(0x0058, "zzReadSvarLocal", () -> readDataPair(readLocalAddressFromMcode(), true));
        cFunctions.register(0x0059, "zzReadJvarLocal", () -> readStringVariable(readLocalAddressFromMcode()));
        cFunctions.register(0x005a, "zzPopBvar", () -> dataPointer.writeCurrentByte(popInteger() & 0xff));
        cFunctions.register(0x005b, "zzPopWvar", () ->
                dataPointer.writeUnsignedShort(popInteger() & 0xffff, mcodeByteOrder));
        cFunctions.register(0x005c, "zzPopDvar", () -> {
            dataStackPointer.popInt32(mcodeByteOrder);
            dataPointer.writeUnsignedInt(Integer.toUnsignedLong(dataStackPointer.popInt32(mcodeByteOrder)),
                    mcodeByteOrder);
        });
        cFunctions.register(0x005d, "zzPopLvar", () -> writeDataPair(accessAddress(), false));
        cFunctions.register(0x005e, "zzPopQvar", () -> writeDataPair(accessAddress(), true));
        cFunctions.register(0x005f, "zzPopSvar", () -> writeDataPair(accessAddress(), true));
        cFunctions.register(0x0060, "zzPopMemory", () -> copyMemory(false));
        cFunctions.registerAlias(0x0061, "zzPopMemory", 0x0060);
        cFunctions.register(0x0062, "zzPopMemoryWithResult", () -> copyMemory(true));
        cFunctions.register(0x0063, "zzWriteBvar", () -> writeDataVariable(1));
        cFunctions.register(0x0064, "zzWriteWvar", () -> writeDataVariable(2));
        cFunctions.register(0x0065, "zzWriteDvar", () -> writeDataVariable(4));
        cFunctions.register(0x0066, "zzWriteLvar", () -> writeDataPair(readDataAddressFromMcode(), false));
        cFunctions.register(0x0067, "zzWriteQvar", () -> writeDataPair(readDataAddressFromMcode(), true));
        cFunctions.register(0x0068, "zzWriteSvar", () -> writeDataPair(readDataAddressFromMcode(), true));
        cFunctions.register(0x0069, "zzWriteBvarLocal", () -> writeLocalVariable(1));
        cFunctions.register(0x006a, "zzWriteWvarLocal", () -> writeLocalVariable(2));
        cFunctions.register(0x006b, "zzWriteDvarLocal", () -> writeLocalVariable(4));
        cFunctions.register(0x006c, "zzWriteLvarLocal", () -> writeDataPair(readLocalAddressFromMcode(), false));
        cFunctions.register(0x006d, "zzWriteQvarLocal", () -> writeDataPair(readLocalAddressFromMcode(), true));
        cFunctions.register(0x006e, "zzWriteSvarLocal", () -> writeDataPair(readLocalAddressFromMcode(), true));
        cFunctions.register(0x006f, "zzClearBvar", () -> dataPointer.writeCurrentByte(0));
        cFunctions.register(0x0070, "zzClearWvar", () -> dataPointer.writeUnsignedShort(0, mcodeByteOrder));
        cFunctions.register(0x0071, "zzClearDvar", () -> dataPointer.writeUnsignedInt(0, mcodeByteOrder));
        cFunctions.register(0x0072, "zzClearLvar", () -> writeAccessLong(0));
        cFunctions.register(0x0073, "zzClearFvar", () -> writeAccessLong(0));
        cFunctions.register(0x0074, "zzClearSvar", this::clearStringVariable);
        cFunctions.register(0x0075, "zzClearMemory", this::clearMemory);
        cFunctions.registerAlias(0x0076, "zzClearMemory", 0x0075);
        cFunctions.register(0x0077, "zzIncBvar", () ->
                dataPointer.writeCurrentByte((dataPointer.peekUnsignedByte() + 1) & 0xff));
        cFunctions.register(0x0078, "zzIncWvar", () ->
                dataPointer.writeUnsignedShort((dataPointer.readUnsignedShort(mcodeByteOrder) + 1) & 0xffff,
                        mcodeByteOrder));
        cFunctions.register(0x0079, "zzIncDvar", () ->
                dataPointer.writeUnsignedInt((dataPointer.readUnsignedInt(mcodeByteOrder) + 1) & 0xffff_ffffL,
                        mcodeByteOrder));
        cFunctions.register(0x007a, "zzIncLvar", () -> writeAccessLong(readAccessLong() + 1));
        cFunctions.register(0x007b, "zzDecBvar", () ->
                dataPointer.writeCurrentByte((dataPointer.peekUnsignedByte() - 1) & 0xff));
        cFunctions.register(0x007c, "zzDecWvar", () ->
                dataPointer.writeUnsignedShort((dataPointer.readUnsignedShort(mcodeByteOrder) - 1) & 0xffff,
                        mcodeByteOrder));
        cFunctions.register(0x007d, "zzDecDvar", () ->
                dataPointer.writeUnsignedInt((dataPointer.readUnsignedInt(mcodeByteOrder) - 1) & 0xffff_ffffL,
                        mcodeByteOrder));
        cFunctions.register(0x007e, "zzDecLvar", () -> writeAccessLong(readAccessLong() - 1));
        cFunctions.register(0x007f, "zzSetBvar", () -> dataPointer.writeCurrentByte(1));
        cFunctions.register(0x0080, "zzSetWvar", () -> dataPointer.writeUnsignedShort(1, mcodeByteOrder));
        cFunctions.register(0x0081, "zzSetDvar", () -> dataPointer.writeUnsignedInt(1, mcodeByteOrder));
        cFunctions.register(0x0082, "zzSetLvar", () -> writeAccessLong(1));
        cFunctions.register(0x0085, "zzAddBvar", () -> adjustAccessInteger(1, false));
        cFunctions.register(0x0086, "zzAddWvar", () -> adjustAccessInteger(2, false));
        cFunctions.register(0x0087, "zzAddDvar", () -> adjustAccessInteger(4, false));
        cFunctions.register(0x0088, "zzAddLvar", () -> adjustAccessLong(false));
        cFunctions.register(0x0089, "zzAddFvar", () -> adjustAccessFloat(false));
        cFunctions.register(0x008a, "zzSubBvar", () -> adjustAccessInteger(1, true));
        cFunctions.register(0x008b, "zzSubWvar", () -> adjustAccessInteger(2, true));
        cFunctions.register(0x008c, "zzSubDvar", () -> adjustAccessInteger(4, true));
        cFunctions.register(0x008d, "zzSubLvar", () -> adjustAccessLong(true));
        cFunctions.register(0x008e, "zzSubFvar", () -> adjustAccessFloat(true));
        cFunctions.register(0x008f, "byteLoad", () -> loadMemoryValue(1));
        cFunctions.register(0x0090, "wordLoad", () -> loadMemoryValue(2));
        cFunctions.register(0x0091, "doubleLoad", () -> loadMemoryValue(4));
        cFunctions.register(0x0092, "byteStore", () -> storeMemoryValue(1));
        cFunctions.register(0x0093, "wordStore", () -> storeMemoryValue(2));
        cFunctions.register(0x0094, "doubleStore", () -> storeMemoryValue(4));
        for (int number = 0x0095; number <= 0x009f; number++) {
            int value = number - 0x0095;
            cFunctions.register(number, "zz" + value, () -> pushQuad(value));
        }
        cFunctions.register(0x00a0, "zzWord", () -> pushQuad(mcodePointer.readUnsignedWord(mcodeByteOrder)));
        cFunctions.register(0x00a1, "zzMword", () ->
                pushQuad(0xffff_0000 | mcodePointer.readUnsignedWord(mcodeByteOrder)));
        cFunctions.register(0x00a2, "zzDouble", () ->
                pushQuad((int) mcodePointer.readUnsignedInt(mcodeByteOrder)));
        cFunctions.register(0x00a3, "zzQuad", this::pushQuadLiteral);
        cFunctions.register(0x00a4, "zzSliteralOdd", () -> pushStringLiteral(true));
        cFunctions.register(0x00a5, "zzSliteralEven", () -> pushStringLiteral(false));
        cFunctions.register(0x00a6, "c_atof", this::parseFloating);
        String[] floatingNames = { "ZERO", "ONE", "E", "LOG2E", "LOG10E", "LN2", "LN10",
                "PI", "PI_2", "PI_4", "1_PI", "2_PI", "2_SQRTPI", "SQRT2", "SQRT1_2" };
        double[] floatingValues = { 0.0, 1.0, 2.7182818284590452354, 1.4426950408889634074,
                0.43429448190325182765, 0.693147180559945309417, 2.30258509299404568402,
                3.14159265358979323846, 1.57079632679489661923, 0.78539816339744830962,
                0.31830988618379067154, 0.63661977236758134308, 1.12837916709551257390,
                1.41421356237309504880, 0.70710678118654752440 };
        for (int index = 0; index < floatingValues.length; index++) {
            double value = floatingValues[index];
            cFunctions.register(0x00a7 + index, "c_M_" + floatingNames[index], () -> pushFloating(value));
        }
        cFunctions.register(0x00b6, "stackPointer", () ->
                pushStackLocation(dataStackPointer, DATA_STACK_ADDRESS, (int) mcodeInfo.dataStackSize()));
        cFunctions.register(0x00b7, "returnStackPointer", () ->
                pushStackLocation(returnStackPointer, RETURN_STACK_ADDRESS, (int) mcodeInfo.returnStackSize()));
        cFunctions.register(0x00b8, "zzDataArear", () -> {
            dataStackPointer.pushInt32(DATA_ADDRESS, mcodeByteOrder);
            dataStackPointer.pushInt32((int) mcodeInfo.dataSize(), mcodeByteOrder);
        });
        cFunctions.register(0x00b9, "seisubuWoEru", () -> dataStackPointer.setInt32(0, 0, mcodeByteOrder));
        cFunctions.register(0x00ba, "syosubuWoEru", () -> {
            int fraction = dataStackPointer.peekInt32(0, mcodeByteOrder);
            dataStackPointer.setInt32(1, fraction, mcodeByteOrder);
            dataStackPointer.setInt32(0, 0, mcodeByteOrder);
        });
        cFunctions.register(0x00bb, "seisubuWoClear", () -> dataStackPointer.setInt32(1, 0, mcodeByteOrder));
        cFunctions.register(0x00bc, "seisuToSyosuWoPack", this::composeStringInfo);
        cFunctions.register(0x00bd, "seisuToSyosuWoUnpack", this::splitStringInfo);
        cFunctions.register(0x00be, "mojiretuJyouhouBunkai", this::splitStringInfo);
        cFunctions.register(0x00bf, "mojiretuJyouhouGousei", this::composeStringInfo);
        cFunctions.register(0x00ec, "zzIf", this::ifBranch);
        cFunctions.register(0x00ed, "zzNotif", this::notIfBranch);
        cFunctions.register(0x00ee, "zzDO", this::doLoop);
        cFunctions.register(0x00ef, "zzLoop", this::loop);
        cFunctions.register(0x00f0, "zzBreakLoop", this::breakLoop);
        cFunctions.register(0x00f1, "kaisu", () -> pushQuad(returnStackPointer.peekInt32(0, mcodeByteOrder)));
        cFunctions.register(0x00f2, "kaisuM1", () -> pushReturnCount(0, -1));
        cFunctions.register(0x00f3, "kaisuP1", () -> pushReturnCount(0, 1));
        cFunctions.register(0x00f4, "zenKausu", () -> pushReturnCount(1, 0));
        cFunctions.register(0x00f5, "sotogawaKaisu", () -> pushReturnCount(2, 0));
        cFunctions.register(0x00f6, "sotogawaKaisuM1", () -> pushReturnCount(2, -1));
        cFunctions.register(0x00f7, "sotogawaKaisuP1", () -> pushReturnCount(2, 1));
        cFunctions.register(0x00f8, "sotogawaZenKaisu", () -> pushReturnCount(3, 0));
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
        cFunctions.register(0x00ff, "isTrue", () -> {
            int value = dataStackPointer.peekInt32(1, mcodeByteOrder);
            dataStackPointer.setInt32(1, value != 0 ? 1 : 0, mcodeByteOrder);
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
        cFunctions.register(0x010b, "kake", () -> {
            int multiplier = popInteger();
            int value = dataStackPointer.peekInt32(1, mcodeByteOrder);
            dataStackPointer.setInt32(1, value * multiplier, mcodeByteOrder);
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
        cFunctions.register(0x010e, "syouToAmari", () -> {
            int divisor = popInteger();
            int dividend = popInteger();
            pushQuad(dividend / divisor);
            pushQuad(dividend % divisor);
        });
        cFunctions.register(0x010f, "amari", () -> {
            int divisor = popInteger();
            int dividend = dataStackPointer.peekInt32(1, mcodeByteOrder);
            dataStackPointer.setInt32(1, dividend % divisor, mcodeByteOrder);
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
        cFunctions.register(0x0116, "tisaiHou", () -> {
            int right = popInteger();
            int left = popInteger();
            pushQuad(Math.min(left, right));
        });
        cFunctions.register(0x0117, "ookiiHou", () -> {
            int right = popInteger();
            int left = popInteger();
            pushQuad(Math.max(left, right));
        });
        cFunctions.register(0x0118, "isHanni", () -> {
            int maximum = popInteger();
            int minimum = popInteger();
            int value = popInteger();
            pushQuad(value >= minimum && value <= maximum ? 1 : 0);
        });
        cFunctions.register(0x0119, "dotirakaniHitosii", () -> {
            int second = popInteger();
            int first = popInteger();
            int value = popInteger();
            pushQuad(value == first || value == second ? 1 : 0);
        });
        cFunctions.register(0x011a, "fusu", () -> pushQuad(-popInteger()));
        cFunctions.register(0x011b, "zettaiti", () -> pushQuad(Math.abs(popInteger())));
        cFunctions.register(0x011c, "fukusya", () -> {
            int high = dataStackPointer.peekInt32(0, mcodeByteOrder);
            int low = dataStackPointer.peekInt32(1, mcodeByteOrder);
            dataStackPointer.pushInt32(low, mcodeByteOrder);
            dataStackPointer.pushInt32(high, mcodeByteOrder);
        });
        cFunctions.register(0x011d, "pairDeFukusya", () -> {
            int secondHigh = dataStackPointer.peekInt32(0, mcodeByteOrder);
            int secondLow = dataStackPointer.peekInt32(1, mcodeByteOrder);
            int firstHigh = dataStackPointer.peekInt32(2, mcodeByteOrder);
            int firstLow = dataStackPointer.peekInt32(3, mcodeByteOrder);
            dataStackPointer.pushInt32(firstLow, mcodeByteOrder);
            dataStackPointer.pushInt32(firstHigh, mcodeByteOrder);
            dataStackPointer.pushInt32(secondLow, mcodeByteOrder);
            dataStackPointer.pushInt32(secondHigh, mcodeByteOrder);
        });
        cFunctions.register(0x011e, "koukan", this::swapValues);
        cFunctions.register(0x011f, "isSei", () -> {
            int value = dataStackPointer.peekInt32(1, mcodeByteOrder);
            dataStackPointer.setInt32(1, value >= 0 ? 1 : 0, mcodeByteOrder);
        });
        cFunctions.register(0x0120, "isSeiNoKazu", () -> {
            int value = dataStackPointer.peekInt32(1, mcodeByteOrder);
            dataStackPointer.setInt32(1, value > 0 ? 1 : 0, mcodeByteOrder);
        });
        cFunctions.register(0x0121, "isFu", () -> {
            int value = dataStackPointer.peekInt32(1, mcodeByteOrder);
            dataStackPointer.setInt32(1, value < 0 ? 1 : 0, mcodeByteOrder);
        });
        cFunctions.register(0x0122, "sute", () -> dataStackPointer.moveSlots(2));
        cFunctions.register(0x0123, "nibannmeWoSute", () -> {
            int high = dataStackPointer.popInt32(mcodeByteOrder);
            int low = dataStackPointer.popInt32(mcodeByteOrder);
            dataStackPointer.setInt32(1, low, mcodeByteOrder);
            dataStackPointer.setInt32(0, high, mcodeByteOrder);
        });
        cFunctions.register(0x0124, "futatuSute", () -> dataStackPointer.moveSlots(4));
        cFunctions.register(0x0125, "jyogeNibbleKoukan", () -> {
            int value = dataStackPointer.peekInt32(1, mcodeByteOrder);
            dataStackPointer.setInt32(1, (value & 0xffff_ff00)
                    | ((value & 0x0f) << 4) | ((value >>> 4) & 0x0f), mcodeByteOrder);
        });
        cFunctions.register(0x0126, "jyogeByteKoukan", () -> {
            int value = dataStackPointer.peekInt32(1, mcodeByteOrder);
            dataStackPointer.setInt32(1, (value & 0xffff_0000)
                    | ((value & 0xff) << 8) | ((value >>> 8) & 0xff), mcodeByteOrder);
        });
        cFunctions.registerAlias(0x0127, "jyogeByteKoukan", 0x0126);
        cFunctions.register(0x0128, "jyogeWordKoukan", () -> {
            int value = dataStackPointer.peekInt32(1, mcodeByteOrder);
            dataStackPointer.setInt32(1, Integer.rotateLeft(value, 16), mcodeByteOrder);
        });
        cFunctions.register(0x0129, "doubleSwap", () -> {
            int value = dataStackPointer.peekInt32(1, mcodeByteOrder);
            dataStackPointer.setInt32(1, Integer.reverseBytes(value), mcodeByteOrder);
        });
        cFunctions.register(0x012a, "watasihaBigEndian", () ->
                pushQuad(mcodeByteOrder == ByteOrder.BIG_ENDIAN ? 1 : 0));
        cFunctions.register(0x012b, "watasihaLittleEndian", () ->
                pushQuad(mcodeByteOrder == ByteOrder.LITTLE_ENDIAN ? 1 : 0));
        cFunctions.register(0x012c, "jyouiNibble", () -> maskStackValue(4, 0x0f));
        cFunctions.register(0x012d, "kaiNibble", () -> maskStackValue(0, 0x0f));
        cFunctions.register(0x012e, "jyouiByte", () -> maskStackValue(8, 0xff));
        cFunctions.register(0x012f, "kaiByte", () -> maskStackValue(0, 0xff));
        cFunctions.register(0x0130, "jyouiWord", () -> maskStackValue(16, 0xffff));
        cFunctions.register(0x0131, "kaiWord", () -> maskStackValue(0, 0xffff));
        cFunctions.register(0x0132, "hidariShift", () -> shiftStackValue(false));
        cFunctions.register(0x0133, "migiShift", () -> shiftStackValue(true));
        cFunctions.register(0x0134, "zzAnd", () -> applyStackBitwise((left, right) -> left & right));
        cFunctions.register(0x0135, "zzOr", () -> applyStackBitwise((left, right) -> left | right));
        cFunctions.register(0x0136, "zzXor", () -> applyStackBitwise((left, right) -> left ^ right));
        cFunctions.register(0x0137, "zzNot", () -> {
            int value = dataStackPointer.peekInt32(1, mcodeByteOrder);
            dataStackPointer.setInt32(1, ~value, mcodeByteOrder);
        });
        cFunctions.register(0x0138, "zzAndWimm", () -> {
            int mask = mcodePointer.readUnsignedWord(mcodeByteOrder);
            dataStackPointer.setInt32(1, dataStackPointer.peekInt32(1, mcodeByteOrder) & mask, mcodeByteOrder);
        });
        cFunctions.register(0x0139, "zzAndDimm", () -> {
            int mask = (int) mcodePointer.readUnsignedInt(mcodeByteOrder);
            dataStackPointer.setInt32(1, dataStackPointer.peekInt32(1, mcodeByteOrder) & mask, mcodeByteOrder);
        });
        cFunctions.register(0x013a, "zzOrWimm", () -> {
            int mask = mcodePointer.readUnsignedWord(mcodeByteOrder);
            dataStackPointer.setInt32(1, dataStackPointer.peekInt32(1, mcodeByteOrder) | mask, mcodeByteOrder);
        });
        cFunctions.register(0x013b, "zzOrDimm", () -> {
            int mask = (int) mcodePointer.readUnsignedInt(mcodeByteOrder);
            dataStackPointer.setInt32(1, dataStackPointer.peekInt32(1, mcodeByteOrder) | mask, mcodeByteOrder);
        });
        cFunctions.register(0x013c, "pack", () -> {
            int low = popInteger() & 0xffff;
            int high = dataStackPointer.peekInt32(1, mcodeByteOrder) & 0xffff;
            dataStackPointer.setInt32(1, (high << 16) | low, mcodeByteOrder);
        });
        cFunctions.register(0x013d, "unpack", () -> {
            int value = dataStackPointer.peekInt32(1, mcodeByteOrder);
            dataStackPointer.setInt32(1, value >>> 16, mcodeByteOrder);
            pushQuad(value & 0xffff);
        });
        cFunctions.register(0x013e, "mitasu", this::fillMemory);
        cFunctions.register(0x013f, "tenso", this::transferMemory);
        cFunctions.registerAlias(0x0140, "tenso", 0x013f);
        cFunctions.register(0x0162, "sentoKetasuSeigen", () -> limitString(true));
        cFunctions.register(0x0163, "matubiKetasuSeigen", () -> limitString(false));
        cFunctions.register(0x0164, "zzPopJvar", () -> popStringVariable(false));
        cFunctions.register(0x0165, "zzWriteJvar", () -> writeStringInstance(false, false));
        cFunctions.register(0x0166, "zzWriteJvarLocal", () -> writeStringInstance(true, false));
        cFunctions.register(0x0167, "mojiretuJittaiWoIre", this::storeStringDescriptor);
        cFunctions.register(0x0161, "zzCtoS", this::characterToString);
        cFunctions.register(0x015f, "isKuretu", () -> testStringEmpty(false));
        cFunctions.register(0x0160, "isNotKuretu", () -> testStringEmpty(true));
        cFunctions.register(0x0169, "zzClearJvar", this::clearStringInstance);
        cFunctions.registerAlias(0x0168, "zzClearJvar", 0x0169);
        cFunctions.register(0x016a, "mojiretuJittaiWoSansyo", this::readStringInstance);
        cFunctions.register(0x016b, "zzPopXvar", () -> popStringVariable(true));
        cFunctions.register(0x016c, "zzWriteXvar", () -> writeStringInstance(false, true));
        cFunctions.register(0x016d, "zzWriteXvarLocal", () -> writeStringInstance(true, true));
        cFunctions.register(0x016f, "tanjyunMojiretuJittaiWoClear", this::clearFixedString);
        cFunctions.register(0x0171, "chgDefaultStruct", this::changeDefaultStructure);
        cFunctions.registerAlias(0x0170, "chgDefaultStruct", 0x0171);
        cFunctions.register(0x0172, "mojiretuJittaiJohoWoEru", () -> { });
        cFunctions.register(0x0173, "tuikaYoyu", () -> stringRemainingCapacity(false));
        cFunctions.register(0x0174, "tuikaYoyuForJinfo", () -> stringRemainingCapacity(true));
        cFunctions.register(0x0175, "hidariTuikaYoyu", () -> stringLeftMargin(false));
        cFunctions.register(0x0176, "hidariTuikaYoyuForJinfo", () -> stringLeftMargin(true));
        cFunctions.register(0x0177, "itiMojiTuika", () -> appendCharacter(false));
        cFunctions.register(0x0178, "itiMojiTuikaForJinfo", () -> appendCharacter(true));
        cFunctions.register(0x0179, "itiMojiHigaTuika", () -> prependCharacter(false));
        cFunctions.register(0x017a, "itiMojiHigaTuikaForJinfo", () -> prependCharacter(true));
        cFunctions.register(0x017b, "tuika", () -> appendString(false));
        cFunctions.register(0x017c, "tuikaForJinfo", () -> appendString(true));
        cFunctions.register(0x017d, "higaTuika", () -> prependString(false));
        cFunctions.register(0x017e, "higaTuikaForJinfo", () -> prependString(true));
        cFunctions.register(0x017f, "fillSpace", () -> fillStringSpaces(false));
        cFunctions.register(0x0180, "fillSpaceForJinfo", () -> fillStringSpaces(true));
        cFunctions.register(0x0181, "migiYose", () -> alignString(false, true, false));
        cFunctions.register(0x0182, "migiYoseForJinfo", () -> alignString(true, true, false));
        cFunctions.register(0x0183, "sukosiMigiYose", () -> alignString(false, true, true));
        cFunctions.register(0x0184, "sukosiMigiYoseForJinfo", () -> alignString(true, true, true));
        cFunctions.register(0x0185, "hidariYose", () -> alignString(false, false, false));
        cFunctions.register(0x0186, "hidariYoseForJinfo", () -> alignString(true, false, false));
        cFunctions.register(0x0187, "sukosiHidariYose", () -> alignString(false, false, true));
        cFunctions.register(0x0188, "sukosiHidariYoseForJinfo", () -> alignString(true, false, true));
        cFunctions.register(0x0189, "jittaiCountSettei", () -> setStringHeader(false, false));
        cFunctions.register(0x018a, "jittaiCountSetteiForJinfo", () -> setStringHeader(true, false));
        cFunctions.register(0x018b, "jittaiOffsetSettei", () -> setStringHeader(false, true));
        cFunctions.register(0x018c, "jittaiOffsetSetteiForJinfo", () -> setStringHeader(true, true));
        cFunctions.register(0x018d, "ooMojiHenkan", () -> uppercaseString(false));
        cFunctions.register(0x018e, "ooMojiHenkanForJinfo", () -> uppercaseString(true));
        cFunctions.register(0x018f, "itiBaitoSakujyoForJvar", () -> cutString(0, false, false, false, false));
        cFunctions.register(0x0190, "itiBaitoSakujyo", () -> cutString(1, false, false, false, false));
        cFunctions.register(0x0191, "itiBaitoSakujyoForJinfo", () -> cutString(2, false, false, false, false));
        cFunctions.register(0x0192, "itiMojiSakujyoForJvar", () -> cutString(0, false, true, false, false));
        cFunctions.register(0x0193, "itiMojiSakujyo", () -> cutString(1, false, true, false, false));
        cFunctions.register(0x0194, "itiMojiSakujyoForJinfo", () -> cutString(2, false, true, false, false));
        cFunctions.register(0x0195, "itiBaitoMigiSakujyoForJvar", () -> cutString(0, true, false, false, false));
        cFunctions.register(0x0196, "itiBaitoMigiSakujyo", () -> cutString(1, true, false, false, false));
        cFunctions.register(0x0197, "itiBaitoMigiSakujyoForJinfo", () -> cutString(2, true, false, false, false));
        cFunctions.register(0x0198, "itiMojiMigiSakujyoForJvar", () -> cutString(0, true, true, false, false));
        cFunctions.register(0x0199, "itiMojiMigiSakujyo", () -> cutString(1, true, true, false, false));
        cFunctions.register(0x019a, "itiMojiMigiSakujyoForJinfo", () -> cutString(2, true, true, false, false));
        cFunctions.register(0x019b, "itiBaitoKiridasiForJvar", () -> cutString(0, false, false, false, true));
        cFunctions.register(0x019c, "itiBaitoKiridasi", () -> cutString(1, false, false, false, true));
        cFunctions.register(0x019d, "itiBaitoKiridasiForJinfo", () -> cutString(2, false, false, false, true));
        cFunctions.register(0x019e, "itiMojiKiridasiForJvar", () -> cutString(0, false, true, false, true));
        cFunctions.register(0x019f, "itiMojiKiridasi", () -> cutString(1, false, true, false, true));
        cFunctions.register(0x01a0, "itiMojiKiridasiForJinfo", () -> cutString(2, false, true, false, true));
        cFunctions.register(0x01a1, "itiBaitoMigiKiridasiForJvar", () -> cutString(0, true, false, false, true));
        cFunctions.register(0x01a2, "itiBaitoMigiKiridasi", () -> cutString(1, true, false, false, true));
        cFunctions.register(0x01a3, "itiBaitoMigiKiridasiForJinfo", () -> cutString(2, true, false, false, true));
        cFunctions.register(0x01a4, "itiMojiMigiKiridasiForJvar", () -> cutString(0, true, true, false, true));
        cFunctions.register(0x01a5, "itiMojiMigiKiridasi", () -> cutString(1, true, true, false, true));
        cFunctions.register(0x01a6, "itiMojiMigiKiridasiForJinfo", () -> cutString(2, true, true, false, true));
        cFunctions.register(0x01a7, "baitoRetuKiridasiForJvar", () -> cutString(0, false, false, true, true));
        cFunctions.register(0x01a8, "baitoRetuKiridasi", () -> cutString(1, false, false, true, true));
        cFunctions.register(0x01a9, "baitoRetuKiridasiForJinfo", () -> cutString(2, false, false, true, true));
        cFunctions.register(0x01aa, "baitoRetuMigiKiridasiForJvar", () -> cutString(0, true, false, true, true));
        cFunctions.register(0x01ab, "baitoRetuMigiKiridasi", () -> cutString(1, true, false, true, true));
        cFunctions.register(0x01ac, "baitoRetuMigiKiridasiForJinfo", () -> cutString(2, true, false, true, true));
        cFunctions.register(0x01ad, "baitoRetuSakujyoForJvar", () -> cutString(0, false, false, true, false));
        cFunctions.register(0x01ae, "baitoRetuSakujyo", () -> cutString(1, false, false, true, false));
        cFunctions.register(0x01af, "baitoRetuSakujyoForJinfo", () -> cutString(2, false, false, true, false));
        cFunctions.register(0x01b0, "baitoRetuMigiSakujyoForJvar", () -> cutString(0, true, false, true, false));
        cFunctions.register(0x01b1, "baitoRetuMigiSakujyo", () -> cutString(1, true, false, true, false));
        cFunctions.register(0x01b2, "baitoRetuMigiSakujyoForJinfo", () -> cutString(2, true, false, true, false));
        cFunctions.register(0x01b3, "kiridasiForJvar", () -> cutString(0, false, true, true, true));
        cFunctions.register(0x01b4, "kiridasi", () -> cutString(1, false, true, true, true));
        cFunctions.register(0x01b5, "kiridasiForJinfo", () -> cutString(2, false, true, true, true));
        cFunctions.register(0x01b6, "migiKiridasiForJvar", () -> cutString(0, true, true, true, true));
        cFunctions.register(0x01b7, "migiKiridasi", () -> cutString(1, true, true, true, true));
        cFunctions.register(0x01b8, "migiKiridasiForJinfo", () -> cutString(2, true, true, true, true));
        cFunctions.register(0x01b9, "bundanForJvar", () -> splitString(0, true));
        cFunctions.register(0x01ba, "bundan", () -> splitString(1, true));
        cFunctions.register(0x01bb, "bundanForJinfo", () -> splitString(2, true));
        cFunctions.register(0x01bc, "byte_bundanForJvar", () -> splitString(0, false));
        cFunctions.register(0x01bd, "byte_bundan", () -> splitString(1, false));
        cFunctions.register(0x01be, "byte_bundanForJinfo", () -> splitString(2, false));
        cFunctions.register(0x01bf, "sakujyoForJvar", () -> cutString(0, false, true, true, false));
        cFunctions.register(0x01c0, "sakujyo", () -> cutString(1, false, true, true, false));
        cFunctions.register(0x01c1, "sakujyoForJinfo", () -> cutString(2, false, true, true, false));
        cFunctions.register(0x01c2, "migiSakujyoForJvar", () -> cutString(0, true, true, true, false));
        cFunctions.register(0x01c3, "migiSakujyo", () -> cutString(1, true, true, true, false));
        cFunctions.register(0x01c4, "migiSakujyoForJinfo", () -> cutString(2, true, true, true, false));
        cFunctions.register(0x01c5, "kuhakuWoNozokuForJvar", () -> trimStringSpaces(0, false, false));
        cFunctions.register(0x01c6, "kuhakuWoNozoku", () -> trimStringSpaces(1, false, false));
        cFunctions.register(0x01c7, "kuhakuWoNozokuForJinfo", () -> trimStringSpaces(2, false, false));
        cFunctions.register(0x01c8, "migiKuhakuWoNozokuForJvar", () -> trimStringSpaces(0, true, false));
        cFunctions.register(0x01c9, "migiKuhakuWoNozoku", () -> trimStringSpaces(1, true, false));
        cFunctions.register(0x01ca, "migiKuhakuWoNozokuForJinfo", () -> trimStringSpaces(2, true, false));
        cFunctions.register(0x01cb, "tangoKiridasiForJvar", () -> trimStringSpaces(0, false, true));
        cFunctions.register(0x01cc, "tangoKiridasi", () -> trimStringSpaces(1, false, true));
        cFunctions.register(0x01cd, "tangoKiridasiForJinfo", () -> trimStringSpaces(2, false, true));
        cFunctions.register(0x01ce, "mojisu", this::countStringCharacters);
        cFunctions.register(0x01cf, "satanBaito", () -> stringCharacter(false, false, false));
        cFunctions.register(0x01d0, "satanMoji", () -> stringCharacter(false, true, false));
        cFunctions.register(0x01d1, "utanBaito", () -> stringCharacter(true, false, false));
        cFunctions.register(0x01d2, "utanMoji", () -> stringCharacter(true, true, false));
        cFunctions.register(0x01d3, "siteiItiNoMoji", () -> stringCharacter(false, true, true));
        cFunctions.register(0x01d4, "migiSiteiItiNoMoji", () -> stringCharacter(true, true, true));
        cFunctions.register(0x01d5, "toridasi", () -> takeStringCharacters(false));
        cFunctions.register(0x01d6, "migiToridasi", () -> takeStringCharacters(true));
        cFunctions.register(0x01d7, "itiBaitoKensaku", () -> searchStringCharacter(false, false));
        cFunctions.register(0x01d8, "gyakuItiBaitoKensaku", () -> searchStringCharacter(true, false));
        cFunctions.register(0x01d9, "itiMojiKensaku", () -> searchStringCharacter(false, true));
        cFunctions.register(0x01da, "kensaku", () -> searchString(false));
        cFunctions.register(0x01db, "zan_kensakumojiretu", () -> {
            dataStackPointer.pushInt32(searchRemainderAddress, mcodeByteOrder);
            dataStackPointer.pushInt32(searchRemainderLength, mcodeByteOrder);
        });
        cFunctions.register(0x01dc, "baito_retu_kensaku", () -> searchString(true));
        cFunctions.register(0x01dd, "hitosiiMojiretu", () -> compareStrings(false, true, false));
        cFunctions.register(0x01de, "mojiretuHikaku_0", () -> compareStrings(false, false, false));
        cFunctions.register(0x01df, "mojiretuHikaku", () -> compareStrings(true, false, false));
        cFunctions.register(0x01e0, "filenameHikaku", () -> compareStrings(true, false, true));
        cFunctions.register(0x01e1, "isKanjiDaiitiBaito_SJIS",
                () -> transformInteger(value -> isLeadByte(value & 0xff) ? 1 : 0));
        cFunctions.register(0x01e2, "isKanjiDaiitiBaito_EUC",
                () -> transformInteger(value -> (value & 0x80) != 0 ? 1 : 0));
        cFunctions.register(0x01e3, "isKanjiDaiitiBaito",
                () -> transformInteger(value -> isLeadByte(value & 0xff) ? 1 : 0));
        cFunctions.register(0x01e4, "isKanjiCode",
                () -> transformInteger(value -> (value & 0xffff) > 255 ? 1 : 0));
        cFunctions.register(0x01e5, "isHankakuKana",
                () -> transformInteger(value -> (value & 0xffff) >= 0xa1 && (value & 0xffff) <= 0xdf ? 1 : 0));
        cFunctions.register(0x01e6, "mojiHaba",
                () -> transformInteger(value -> (value & 0xffff) > 255 ? 2 : 1));
        cFunctions.register(0x01e7, "hyojiHaba",
                () -> transformInteger(value -> (value & 0xffff) > 255 ? 2 : 1));
        cFunctions.register(0x01e8, "isKuhaku", () -> transformInteger(value -> {
            int character = value & 0xffff;
            return isStringSpace(character, character > 255 ? 2 : 1) ? 1 : 0;
        }));
        cFunctions.register(0x01e9, "konoBaitoSu", () -> stringByteLength(true));
        cFunctions.register(0x01ea, "baitoSuWoEru", () -> stringByteLength(false));
        cFunctions.registerAlias(0x01eb, "baitoSuWoEru", 0x01ea);
        cFunctions.register(0x01ec, "sizeHenko", () -> {
            int length = popInteger();
            dataStackPointer.setInt32(0, length, mcodeByteOrder);
        });
        cFunctions.register(0x01ed, "sizeGensyo", this::decreaseStringSize);
        cFunctions.register(0x01ee, "c_sjis_to_jis", () -> transformInteger(value -> convertJis(value, false)));
        cFunctions.register(0x01ef, "c_jis_to_sjis", () -> transformInteger(value -> convertJis(value, true)));
        cFunctions.register(0x01f0, "itiMojiOhmojiHenkan", () -> transformInteger(value -> uppercaseCharacter(value & 0xffff)));
        cFunctions.register(0x01f1, "itiMojiSutiHenkan", () -> characterToNumber(false));
        cFunctions.register(0x01f2, "itiMojiSutiHenkanHex", () -> characterToNumber(true));
        cFunctions.register(0x01f3, "itiMojiZenkakuHenkan", () -> transformInteger(Dispatcher::fullwidthCharacter));
        cFunctions.register(0x01f4, "isKuhakuMatahaSeparator", () -> transformInteger(Dispatcher::isSpaceOrSeparator));
        cFunctions.register(0x01f5, "is_S_Kuretu", () -> stackStringEmpty(false));
        cFunctions.register(0x01f6, "is_S_NotKuretu", () -> stackStringEmpty(true));
        cFunctions.register(0x01f7, "S_itiBaitoSakujyo", () -> cutString(3, false, false, false, false));
        cFunctions.register(0x01f8, "S_itiBaitoMigiSakujyo", () -> cutString(3, true, false, false, false));
        cFunctions.register(0x01f9, "S_itiMojiSakujyo", () -> cutString(3, false, true, false, false));
        cFunctions.register(0x01fa, "S_itiMojiMigiSakujyo", () -> cutString(3, true, true, false, false));
        cFunctions.register(0x01fb, "S_itiBaitoKiridasi", () -> cutString(3, false, false, false, true));
        cFunctions.register(0x01fc, "S_itiBaitoMigiKiridasi", () -> cutString(3, true, false, false, true));
        cFunctions.register(0x01fd, "S_itiMojiKiridasi", () -> cutString(3, false, true, false, true));
        cFunctions.register(0x01fe, "S_itiMojiMigiKiridasi", () -> cutString(3, true, true, false, true));
        cFunctions.register(0x01ff, "S_baitoRetuKiridasi", () -> cutString(3, false, false, true, true));
        cFunctions.register(0x0200, "S_baitoRetuMigiKiridasi", () -> cutString(3, true, false, true, true));
        cFunctions.register(0x0201, "S_baitoRetuSakujyo", () -> cutString(3, false, false, true, false));
        cFunctions.register(0x0202, "S_baitoRetuMigiSakujyo", () -> cutString(3, true, false, true, false));
        cFunctions.register(0x0203, "S_kiridasi", () -> cutString(3, false, true, true, true));
        cFunctions.register(0x0204, "S_migiKiridasi", () -> cutString(3, true, true, true, true));
        cFunctions.register(0x0205, "S_bundan", () -> splitString(3, true));
        cFunctions.register(0x0206, "S_baitoRetuBundan", () -> splitString(3, false));
        cFunctions.register(0x0207, "S_sakujyo", () -> cutString(3, false, true, true, false));
        cFunctions.register(0x0208, "S_migiSakujyo", () -> cutString(3, true, true, true, false));
        cFunctions.register(0x0209, "S_kuhakuWoNozku", () -> trimStackStringSpaces(false, false, false));
        cFunctions.register(0x020a, "S_migiKuhakuWoNozku", () -> trimStackStringSpaces(true, false, false));
        cFunctions.register(0x020b, "S_tangoKiridasi", () -> trimStackStringSpaces(false, true, false));
        cFunctions.register(0x020c, "Mind_tangoKiridasi", () -> trimStackStringSpaces(false, true, true));
        cFunctions.register(0x020d, "S_satanBaito", () -> stringCharacter(false, false, false, true));
        cFunctions.register(0x020e, "S_utanBaito", () -> stringCharacter(true, false, false, true));
        cFunctions.register(0x020f, "S_satanMoji", () -> stringCharacter(false, true, false, true));
        cFunctions.register(0x0210, "S_utanMoji", () -> stringCharacter(true, true, false, true));
        cFunctions.register(0x0211, "S_siteiItiNoMoji", () -> stringCharacter(false, true, true, true));
        cFunctions.register(0x0212, "S_migiSiteiItiNoMoji", () -> stringCharacter(true, true, true, true));
        cFunctions.register(0x0213, "S_baitoRetuWoEru", () -> takeStringCharacters(false, false, true));
        cFunctions.register(0x0214, "S_baitoRetuMigiWoEru", () -> takeStringCharacters(true, false, true));
        cFunctions.register(0x0215, "S_toridasi", () -> takeStringCharacters(false, true, true));
        cFunctions.register(0x0216, "S_migiToridasi", () -> takeStringCharacters(true, true, true));
        cFunctions.register(0x0217, "S_itiMojiKensaku", () -> searchStringCharacter(false, true, true));
        cFunctions.register(0x0218, "S_kensaku", () -> searchString(false, true));
        cFunctions.register(0x0219, "S_sakujyo_mojiretuwo_eru", () -> stringDifference(0, true));
        cFunctions.register(0x021a, "S_sakujyo_baitosuwo_eru", () -> stringDifference(0, false));
        cFunctions.register(0x021b, "S_migi_sakujyo_mojiretuwo_eru", () -> stringDifference(1, true));
        cFunctions.register(0x021c, "S_migi_sakujyo_baitosuwo_eru", () -> stringDifference(1, false));
        cFunctions.register(0x021d, "S_satan_itide_migi_sakujyo_baitosuwo_eru", () -> stringDifference(2, false));
        cFunctions.register(0x021e, "baitoRetuToridasi", () -> takeStringCharacters(false, false, false));
        cFunctions.register(0x021f, "baitoRetuMigiToridasi", () -> takeStringCharacters(true, false, false));
        cFunctions.register(0x0220, "zzUCtoS", this::unicodeCharacterToString);
        cFunctions.register(0x0221, "u_sentoKetasuSeigen", () -> limitUnicodeString(true));
        cFunctions.register(0x0222, "u_matubiKetasuSeigen", () -> limitUnicodeString(false));
        cFunctions.register(0x0223, "u_mojiretuJittaiWoIre", this::storeUnicodeString);
        cFunctions.register(0x0224, "u_itiMojiTuika", () -> appendCharacter(false, true));
        cFunctions.register(0x0225, "u_itiMojiTuikaForJinfo", () -> appendCharacter(true, true));
        cFunctions.register(0x0226, "u_itiMojiHigaTuika", () -> prependCharacter(false, true));
        cFunctions.register(0x0227, "u_itiMojiHigaTuikaForJinfo", () -> prependCharacter(true, true));
        cFunctions.register(0x0228, "u_tuika", () -> appendString(false, true));
        cFunctions.register(0x0229, "u_tuikaForJinfo", () -> appendString(true, true));
        cFunctions.register(0x022a, "u_higaTuika", () -> prependString(false, true));
        cFunctions.register(0x022b, "u_higaTuikaForJinfo", () -> prependString(true, true));
        cFunctions.register(0x022c, "u_itiMojiSakujyoForJvar", () -> cutUnicodeString(0, false, false, false));
        cFunctions.register(0x022d, "u_itiMojiSakujyo", () -> cutUnicodeString(1, false, false, false));
        cFunctions.register(0x022e, "u_itiMojiSakujyoForJinfo", () -> cutUnicodeString(2, false, false, false));
        cFunctions.register(0x022f, "u_itiMojiMigiSakujyoForJvar", () -> cutUnicodeString(0, true, false, false));
        cFunctions.register(0x0230, "u_itiMojiMigiSakujyo", () -> cutUnicodeString(1, true, false, false));
        cFunctions.register(0x0231, "u_itiMojiMigiSakujyoForJinfo", () -> cutUnicodeString(2, true, false, false));
        cFunctions.register(0x0232, "u_itiMojiKiridasiForJvar", () -> cutUnicodeString(0, false, false, true));
        cFunctions.register(0x0233, "u_itiMojiKiridasi", () -> cutUnicodeString(1, false, false, true));
        cFunctions.register(0x0234, "u_itiMojiKiridasiForJinfo", () -> cutUnicodeString(2, false, false, true));
        cFunctions.register(0x0235, "u_itiMojiMigiKiridasiForJvar", () -> cutUnicodeString(0, true, false, true));
        cFunctions.register(0x0236, "u_itiMojiMigiKiridasi", () -> cutUnicodeString(1, true, false, true));
        cFunctions.register(0x0237, "u_itiMojiMigiKiridasiForJinfo", () -> cutUnicodeString(2, true, false, true));
        cFunctions.register(0x0238, "u_kiridasiForJvar", () -> cutUnicodeString(0, false, true, true));
        cFunctions.register(0x0239, "u_kiridasi", () -> cutUnicodeString(1, false, true, true));
        cFunctions.register(0x023a, "u_kiridasiForJinfo", () -> cutUnicodeString(2, false, true, true));
        cFunctions.register(0x023b, "u_migiKiridasiForJvar", () -> cutUnicodeString(0, true, true, true));
        cFunctions.register(0x023c, "u_migiKiridasi", () -> cutUnicodeString(1, true, true, true));
        cFunctions.register(0x023d, "u_migiKiridasiForJinfo", () -> cutUnicodeString(2, true, true, true));
        cFunctions.register(0x023e, "u_bundanForJvar", () -> splitUnicodeString(0));
        cFunctions.register(0x023f, "u_bundan", () -> splitUnicodeString(1));
        cFunctions.register(0x0240, "u_bundanForJinfo", () -> splitUnicodeString(2));
        cFunctions.register(0x0241, "u_sakujyoForJvar", () -> cutUnicodeString(0, false, true, false));
        cFunctions.register(0x0242, "u_sakujyo", () -> cutUnicodeString(1, false, true, false));
        cFunctions.register(0x0243, "u_sakujyoForJinfo", () -> cutUnicodeString(2, false, true, false));
        cFunctions.register(0x0244, "u_migiSakujyoForJvar", () -> cutUnicodeString(0, true, true, false));
        cFunctions.register(0x0245, "u_migiSakujyo", () -> cutUnicodeString(1, true, true, false));
        cFunctions.register(0x0246, "u_migiSakujyoForJinfo", () -> cutUnicodeString(2, true, true, false));
        cFunctions.register(0x0247, "u_mojisu", () -> {
            long length = Integer.toUnsignedLong(dataStackPointer.popInt32(mcodeByteOrder));
            dataStackPointer.popInt32(mcodeByteOrder);
            pushQuad((int) (length >>> 1));
        });
        cFunctions.register(0x0248, "u_satanMoji", () -> unicodeCharacter(false, false, false));
        cFunctions.register(0x0249, "u_utanMoji", () -> unicodeCharacter(true, false, false));
        cFunctions.register(0x024a, "u_siteiItiNoMoji", () -> unicodeCharacter(false, true, false));
        cFunctions.register(0x024b, "u_migiSiteiItiNoMoji", () -> unicodeCharacter(true, true, false));
        cFunctions.register(0x024c, "u_toridasi", () -> takeUnicodeString(false, false));
        cFunctions.register(0x024d, "u_migiToridasi", () -> takeUnicodeString(true, false));
        cFunctions.register(0x024e, "u_itiMojiKensaku", () -> searchUnicodeCharacter(false));
        cFunctions.register(0x024f, "u_kensaku", () -> searchUnicodeString(false));
        cFunctions.register(0x0250, "u_S_itiMojiSakujyo", () -> cutUnicodeString(3, false, false, false));
        cFunctions.register(0x0251, "u_S_itiMojiMigiSakujyo", () -> cutUnicodeString(3, true, false, false));
        cFunctions.register(0x0252, "u_S_itiMojiKiridasi", () -> cutUnicodeString(3, false, false, true));
        cFunctions.register(0x0253, "u_S_itiMojiMigiKiridasi", () -> cutUnicodeString(3, true, false, true));
        cFunctions.register(0x0254, "u_S_kiridasi", () -> cutUnicodeString(3, false, true, true));
        cFunctions.register(0x0255, "u_S_migiKiridasi", () -> cutUnicodeString(3, true, true, true));
        cFunctions.register(0x0256, "u_S_bundan", () -> splitUnicodeString(3));
        cFunctions.register(0x0257, "u_S_sakujyo", () -> cutUnicodeString(3, false, true, false));
        cFunctions.register(0x0258, "u_S_migiSakujyo", () -> cutUnicodeString(3, true, true, false));
        cFunctions.register(0x0259, "u_S_satanMoji", () -> unicodeCharacter(false, false, true));
        cFunctions.register(0x025a, "u_S_utanMoji", () -> unicodeCharacter(true, false, true));
        cFunctions.register(0x025b, "u_S_siteiItiNoMoji", () -> unicodeCharacter(false, true, true));
        cFunctions.register(0x025c, "u_S_migiSiteiItiNoMoji", () -> unicodeCharacter(true, true, true));
        cFunctions.register(0x025d, "u_S_toridasi", () -> takeUnicodeString(false, true));
        cFunctions.register(0x025e, "u_S_migiToridasi", () -> takeUnicodeString(true, true));
        cFunctions.register(0x025f, "u_S_itiMojiKensaku", () -> searchUnicodeCharacter(true));
        cFunctions.register(0x0260, "u_S_kensaku", () -> searchUnicodeString(true));
        cFunctions.register(0x016e, "zzClearXvar", this::clearExtendedVariable);
        cFunctions.register(0x00c0, "wordStore11", () -> {
            int address = popInteger();
            int value = popInteger() & 0xffff;
            writeMemoryValue(address, 2, value < 256 ? value | 0x1100 : value);
        });
        cFunctions.register(0x00c1, "zzHyouji", this::displayString);
        cFunctions.register(0x00c2, "zzDoubleQuateHyouji", this::displayQuotedString);
        cFunctions.register(0x00c3, "zzIchimojiHyouji", () -> writeDeviceBytes(1, popCharacter(false)));
        cFunctions.register(0x00c4, "zzKaigyou", () -> writeDeviceBytes(1, new byte[] { '\n' }));
        cFunctions.register(0x00c5, "zzNibbleHyouji", () -> displayHex(popInteger() & 0xf, 1));
        cFunctions.register(0x00c6, "zzByteHyouji", () -> displayHex(popInteger() & 0xff, 2));
        cFunctions.register(0x00c7, "zzWordHyouji", () -> displayHex(popInteger() & 0xffff, 4));
        cFunctions.register(0x00c8, "zzDoubleHyouji", () -> displayHex(popInteger(), 8));
        cFunctions.register(0x00c9, "zzBaiseidoHyouji", () ->
                writeDeviceBytes(1, Long.toString(popSignedQuad()).getBytes(StandardCharsets.US_ASCII)));
        cFunctions.register(0x00ca, "c_conv_to_string_quad", this::signedQuadToString);
        cFunctions.register(0x00cb, "zzSyosuHyouji", () -> displayFloating(false));
        cFunctions.register(0x00cc, "zzSisuHyouji", () -> displayFloating(true));
        cFunctions.register(0x00cd, "c_conv_to_string_fraction", this::floatingToString);
        cFunctions.register(0x00ce, "zzQuadHyouji", this::displayQuad);
        cFunctions.register(0x00d3, "zzPointBarray", () -> pointArray(false, 1));
        cFunctions.register(0x00d4, "zzPointWarray", () -> pointArray(false, 2));
        cFunctions.register(0x00d5, "zzPointDarray", () -> pointArray(false, 4));
        cFunctions.register(0x00d6, "zzPointQarray", () -> pointArray(false, 8));
        cFunctions.registerAlias(0x00d7, "zzPointQarray", 0x00d6);
        cFunctions.register(0x00d8, "zzPointJXarray", () -> pointArray(false, -1));
        cFunctions.register(0x00d9, "zzPointBarrayLocal", () -> pointArray(true, 1));
        cFunctions.register(0x00da, "zzPointWarrayLocal", () -> pointArray(true, 2));
        cFunctions.register(0x00db, "zzPointDarrayLocal", () -> pointArray(true, 4));
        cFunctions.register(0x00dc, "zzPointQarrayLocal", () -> pointArray(true, 8));
        cFunctions.registerAlias(0x00dd, "zzPointQarrayLocal", 0x00dc);
        cFunctions.register(0x00de, "zzPointJXarrayLocal", () -> pointArray(true, -1));
        cFunctions.register(0x00df, "zzPointConsBarray", () -> pointConstantArray(1, false));
        cFunctions.register(0x00e0, "zzPointConsWarray", () -> pointConstantArray(2, false));
        cFunctions.register(0x00e1, "zzPointConsDarray", () -> pointConstantArray(4, false));
        cFunctions.register(0x00e2, "zzPointConsQarray", () -> pointConstantArray(8, false));
        cFunctions.register(0x00e3, "zzPointConsJarray", () -> pointConstantArray(4, true));
        cFunctions.register(0x00e4, "zzPointStrucVariable", () -> accessIndexedStructure(false, false, false));
        cFunctions.register(0x00e5, "zzPushStrucRecord", () -> accessIndexedStructure(false, false, true));
        cFunctions.register(0x00e6, "zzPointStrucVariableLocal", () -> accessIndexedStructure(true, false, false));
        cFunctions.register(0x00e7, "zzPushStrucRecordLocal", () -> accessIndexedStructure(true, false, true));
        cFunctions.register(0x00e8, "zzRepointTempVariableShort", this::repointTempVariableShort);
        cFunctions.register(0x00e9, "zzRepointTempRecordShort", this::repointTempRecordShort);
        cFunctions.register(0x00ea, "zzRepointTempVariable", () -> accessIndexedStructure(false, true, false));
        cFunctions.register(0x00eb, "zzRepointTempRecord", () -> accessIndexedStructure(false, true, true));
        cFunctions.register(0x00f9, "zzSelect", this::selectBranch);
        cFunctions.register(0x00fa, "zzDcase", () -> numericCase(false));
        cFunctions.register(0x00fb, "zzDrange", () -> numericCase(true));
        cFunctions.register(0x00fc, "zzScase", this::stringCase);
        cFunctions.register(0x0141, "syousuumadewaru", () -> {
            int divisor = popInteger();
            int dividend = popInteger();
            pushFloating((double) dividend / divisor);
        });
        cFunctions.register(0x0142, "syousuka", () -> pushFloating(popInteger()));
        cFunctions.register(0x0143, "seisuka", this::floatingToInteger);
        cFunctions.register(0x0144, "fkuwae", () -> binaryFloating((left, right) -> left + right));
        cFunctions.register(0x0145, "fhiku", () -> binaryFloating((left, right) -> left - right));
        cFunctions.register(0x0146, "fkake", () -> binaryFloating((left, right) -> left * right));
        cFunctions.register(0x0147, "fwaru", () -> binaryFloating((left, right) -> left / right));
        cFunctions.register(0x0148, "fhitosii", () -> compareFloating((left, right) -> left.doubleValue() == right));
        cFunctions.register(0x0149, "fookii", () -> compareFloating((left, right) -> left > right));
        cFunctions.register(0x014a, "ftiisai", () -> compareFloating((left, right) -> left < right));
        cFunctions.register(0x014b, "fijyou", () -> compareFloating((left, right) -> left >= right));
        cFunctions.register(0x014c, "fika", () -> compareFloating((left, right) -> left <= right));
        cFunctions.register(0x014d, "fkotonaru", () -> compareFloating((left, right) -> left.doubleValue() != right));
        cFunctions.register(0x014e, "c_acos", () -> unaryFloating(Math::acos));
        cFunctions.register(0x014f, "c_asin", () -> unaryFloating(Math::asin));
        cFunctions.register(0x0150, "c_atan", () -> unaryFloating(Math::atan));
        cFunctions.register(0x0151, "c_cos", () -> unaryFloating(Math::cos));
        cFunctions.register(0x0152, "c_sin", () -> unaryFloating(Math::sin));
        cFunctions.register(0x0153, "c_tan", () -> unaryFloating(Math::tan));
        cFunctions.register(0x0154, "c_cosh", () -> unaryFloating(Math::cosh));
        cFunctions.register(0x0155, "c_sinh", () -> unaryFloating(Math::sinh));
        cFunctions.register(0x0156, "c_tanh", () -> unaryFloating(Math::tanh));
        cFunctions.register(0x0157, "c_exp", () -> unaryFloating(Math::exp));
        cFunctions.register(0x0158, "c_log", () -> unaryFloating(Math::log));
        cFunctions.register(0x0159, "c_log10", () -> unaryFloating(Math::log10));
        // The C reference returns one for unit bases raised to either infinity.
        cFunctions.register(0x015a, "c_pow", () -> binaryFloating((base, exponent) ->
                Math.abs(base) == 1.0 && Double.isInfinite(exponent) ? 1.0 : Math.pow(base, exponent)));
        cFunctions.register(0x015b, "c_sqrt", () -> unaryFloating(Math::sqrt));
        cFunctions.register(0x015c, "c_fabs", () -> unaryFloating(Math::abs));
        cFunctions.register(0x015d, "c_radian", () -> unaryFloating(value -> (value * Math.PI) / 180.0));
        cFunctions.register(0x015e, "c_degree", () -> unaryFloating(value -> (value * 180.0) / Math.PI));
        // The reference CRT reports an indefinite NaN for an infinite fmod divisor.
        cFunctions.register(0x02ef, "famari", () -> binaryFloating((left, right) ->
                Double.isInfinite(right) ? Double.longBitsToDouble(0xfff8000000000000L) : left % right));
        cFunctions.register(0x0261, "c_mcodeFullFilename", this::pushMcodeFilename);
        cFunctions.register(0x0264, "get_Arg_c", this::pushArgumentCount);
        cFunctions.register(0x0268, "enable_ctrlC_signal", () -> { });
        cFunctions.register(0x026d, "outputDevice", this::outputDevice);
        cFunctions.register(0x0275, "c_ENOENT", () -> pushQuad(2));
        cFunctions.register(0x0276, "c_ENOSPC", () -> pushQuad(28));
        cFunctions.register(0x0277, "c_ENOMEM", () -> pushQuad(12));
        cFunctions.register(0x0278, "c_EINTR", () -> pushQuad(4));
        cFunctions.register(0x0279, "c_ENAMETOOLONG", () -> pushQuad(38));
        cFunctions.register(0x0280, "c_SEEK_SET", () -> pushQuad(0));
        cFunctions.register(0x0281, "c_SEEK_CUR", () -> pushQuad(1));
        cFunctions.register(0x0282, "c_SEEK_END", () -> pushQuad(2));
        cFunctions.register(0x0285, "c_IFMT", () -> pushQuad(0xf000));
        cFunctions.register(0x0286, "c_IFREG", () -> pushQuad(0x8000));
        cFunctions.register(0x0287, "c_IFDIR", () -> pushQuad(0x4000));
        cFunctions.register(0x0290, "c_gmtime", this::pushUtcTime);
        cFunctions.register(0x0296, "c_O_BINARY", () -> pushQuad(0x8000));
        cFunctions.register(0x0297, "c_O_TEXT", () -> pushQuad(0x4000));
        cFunctions.register(0x0298, "c_setmode", this::setFileMode);
        cFunctions.register(0x029a, "c_CLOCKS_PER_SEC", () -> pushQuad(1000));
        cFunctions.register(0x029c, "c_sleep", this::sleepMilliseconds);
        cFunctions.register(0x02a0, "get_process_id", () -> pushQuad((int) ProcessHandle.current().pid()));
        cFunctions.register(0x02a2, "c_STILL_ACTIVE", () -> pushQuad(259));
        cFunctions.register(0x02ac, "c_fd_set_size", () -> pushQuad(260));
        cFunctions.register(0x02ad, "c_FD_ZERO", this::clearSocketSet);
        cFunctions.register(0x02ae, "c_FD_SET", () -> socketSet(false));
        cFunctions.register(0x02af, "c_FD_ISSET", () -> socketSet(true));
        cFunctions.register(0x02d0, "c_CREATE_NEW_CONSOLE", () -> pushQuad(0x10));
        cFunctions.register(0x02d1, "c_DETACHED_PROCESS", () -> pushQuad(0x08));
        cFunctions.register(0x02d2, "c_HIGH_PRIORITY_CLASS", () -> pushQuad(0x80));
        cFunctions.register(0x02d3, "c_IDLE_PRIORITY_CLASS", () -> pushQuad(0x40));
        cFunctions.register(0x02d4, "c_NORMAL_PRIORITY_CLASS", () -> pushQuad(0x20));
        cFunctions.register(0x02d5, "c_REALTIME_PRIORITY_CLASS", () -> pushQuad(0x100));
        cFunctions.register(0x02e6, "c_INFINITE", () -> pushQuad(-1));
        cFunctions.register(0x02e7, "c_WAIT_OBJECT_0", () -> pushQuad(0));
        cFunctions.register(0x02e8, "c_WAIT_ABANDONED_0", () -> pushQuad(0x80));
        cFunctions.register(0x02e9, "c_WAIT_TIMEOUT", () -> pushQuad(258));
        cFunctions.register(0x02ea, "c_HKEY_CLASSES_ROOT", () -> pushQuad(0x80000000));
        cFunctions.register(0x02eb, "c_HKEY_CURRENT_USER", () -> pushQuad(0x80000001));
        cFunctions.register(0x02ec, "c_HKEY_LOCAL_MACHINE", () -> pushQuad(0x80000002));
        cFunctions.register(0x02ed, "c_HKEY_USERS", () -> pushQuad(0x80000003));
        // These reserved entries are explicitly empty in other.c.
        for (int index = 2; index <= 8; index++) {
            cFunctions.register(0x02ee + index, "other_dummy_0" + index, () -> { });
        }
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

    private int caseTableElements() {
        int table = Math.addExact(mcodePointer.position(), mcodePointer.peekSignedWord(mcodeByteOrder));
        mcodePointer.seek(table);
        int elements = mcodePointer.readUnsignedWord(mcodeByteOrder);
        if (elements == 0) {
            throw new IllegalStateException("Branch table must contain at least one entry");
        }
        mcodePointer.requireRange(mcodePointer.position(), elements * Short.BYTES);
        return elements;
    }

    private int relativeTarget(int entry) {
        return Math.addExact(entry, (short) mcodeWordAt(entry));
    }

    private void selectBranch() {
        int elements = caseTableElements();
        int base = mcodePointer.position();
        long index = Integer.toUnsignedLong(popInteger());
        if (index == 0 || index > elements) {
            throw new IndexOutOfBoundsException("Select index " + index + " outside 1.." + elements);
        }
        int entry = Math.addExact(base, ((int) index - 1) * Short.BYTES);
        int offset = (short) mcodeWordAt(entry);
        mcodePointer.seek(Math.addExact(base, offset));
    }

    private int mcodeWordAt(int address) {
        return Short.toUnsignedInt(ByteBuffer.wrap(mcodePointer.bytesAt(address, Short.BYTES))
                .order(mcodeByteOrder).getShort());
    }

    private void numericCase(boolean range) {
        int elements = caseTableElements();
        int entry = mcodePointer.position();
        int value = popInteger();
        for (int i = 0; i < elements; i++, entry += Short.BYTES) {
            mcodePointer.seek(relativeTarget(entry));
            if (i == elements - 1) {
                return;
            }
            int limit = (int) mcodePointer.readUnsignedInt(mcodeByteOrder);
            if (range ? value <= limit : value == limit) {
                return;
            }
        }
    }

    private void stringCase() {
        int elements = caseTableElements();
        int entry = mcodePointer.position();
        long length = Integer.toUnsignedLong(dataStackPointer.popInt32(mcodeByteOrder));
        int address = dataStackPointer.popInt32(mcodeByteOrder);
        for (int i = 0; i < elements; i++, entry += Short.BYTES) {
            mcodePointer.seek(relativeTarget(entry));
            if (i == elements - 1) {
                return;
            }
            int caseLength = mcodePointer.readUnsignedWord(mcodeByteOrder);
            boolean matched = length == caseLength && Arrays.equals(readMemory(address, caseLength),
                    mcodePointer.bytesAt(mcodePointer.position(), caseLength));
            mcodePointer.seek(Math.addExact(mcodePointer.position(), (caseLength + 1) & ~1));
            if (matched) {
                return;
            }
        }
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

    private void pushStackLocation(StackPointer stack, int region, int base) {
        int current = stack.localAddress(0);
        dataStackPointer.pushInt32(region | current, mcodeByteOrder);
        dataStackPointer.pushInt32(region | base, mcodeByteOrder);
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

    private void copyMemory(boolean withResult) {
        long targetLength = Integer.toUnsignedLong(dataStackPointer.popInt32(mcodeByteOrder));
        int target = dataStackPointer.popInt32(mcodeByteOrder);
        long sourceLength = Integer.toUnsignedLong(dataStackPointer.popInt32(mcodeByteOrder));
        int source = dataStackPointer.popInt32(mcodeByteOrder);
        long length = Math.min(sourceLength, targetLength);
        if (length > Integer.MAX_VALUE) {
            throw new IndexOutOfBoundsException("Copy length exceeds supported range: " + length);
        }
        byte[] bytes = readMemory(source, (int) length);
        writeMemory(target, bytes);
        if (withResult) {
            dataStackPointer.pushInt32(addAddress(target, (int) length), mcodeByteOrder);
            dataStackPointer.pushInt32((int) (targetLength - length), mcodeByteOrder);
            pushQuad((int) length);
        }
    }

    private void clearMemory() {
        long length = Integer.toUnsignedLong(dataStackPointer.popInt32(mcodeByteOrder));
        int address = dataStackPointer.popInt32(mcodeByteOrder);
        if (length > Integer.MAX_VALUE) {
            throw new IndexOutOfBoundsException("Clear length exceeds supported range: " + length);
        }
        byte[] bytes = readMemory(address, (int) length);
        Arrays.fill(bytes, (byte) 0);
        writeMemory(address, bytes);
    }

    private int popMemoryLength() {
        long length = Integer.toUnsignedLong(popInteger());
        if (length > Integer.MAX_VALUE) {
            throw new IndexOutOfBoundsException("Memory length exceeds supported range: " + length);
        }
        return (int) length;
    }

    private void fillMemory() {
        int length = popMemoryLength();
        int address = popInteger();
        int value = popInteger();
        byte[] bytes = readMemory(address, length);
        Arrays.fill(bytes, (byte) value);
        writeMemory(address, bytes);
    }

    private void transferMemory() {
        int length = popMemoryLength();
        int target = popInteger();
        int source = popInteger();
        writeMemory(target, readMemory(source, length));
    }

    private void pointAddress(int address) {
        int position = address & ADDRESS_MASK;
        int region = address & ~ADDRESS_MASK;
        if (region == 0) {
            dataPointer.pointMcode(mcodePointer, position);
        } else if (region == DATA_ADDRESS) {
            dataPointer.seek(position);
        } else {
            dataPointer.pointStack(region == DATA_STACK_ADDRESS ? dataStackPointer : returnStackPointer, position);
        }
    }

    private int readAddressOffset() {
        long offset = mcodePointer.readUnsignedInt(mcodeByteOrder);
        if (offset > ADDRESS_MASK) {
            throw new IndexOutOfBoundsException("Address offset exceeds supported range: " + offset);
        }
        return (int) offset;
    }

    private void repointTempVariableShort() {
        int offset = readAddressOffset();
        dataStackPointer.popInt32(mcodeByteOrder);
        int address = dataStackPointer.popInt32(mcodeByteOrder);
        pointAddress(addAddress(address, offset));
    }

    private void repointTempRecordShort() {
        int offset = readAddressOffset();
        int size = (int) mcodePointer.readUnsignedInt(mcodeByteOrder);
        int address = dataStackPointer.peekInt32(1, mcodeByteOrder);
        dataStackPointer.setInt32(1, addAddress(address, offset), mcodeByteOrder);
        dataStackPointer.setInt32(0, size, mcodeByteOrder);
    }

    private long readStructureTableValue(int address) {
        return Integer.toUnsignedLong(ByteBuffer.wrap(mcodePointer.bytesAt(address, Integer.BYTES))
                .order(mcodeByteOrder).getInt());
    }

    private void accessIndexedStructure(boolean local, boolean temporary, boolean record) {
        int table = readAddressOffset();
        long offset;
        if (local) {
            offset = mcodePointer.readUnsignedWord(mcodeByteOrder);
        } else {
            offset = readStructureTableValue(table);
            table = Math.addExact(table, Integer.BYTES);
        }
        long elements = readStructureTableValue(table);
        table = Math.addExact(table, Integer.BYTES);
        while (elements != 0) {
            long size = readStructureTableValue(table);
            table = Math.addExact(table, Integer.BYTES);
            long index = Integer.toUnsignedLong(popInteger());
            if (index == 0 || index > elements) {
                throw new IndexOutOfBoundsException("Structure index " + index + " outside 1.." + elements);
            }
            // C stores local offsets in USHORT and other offsets in ULONG.
            offset = (offset + (index - 1) * size) & (local ? 0xffffL : 0xffff_ffffL);
            elements = readStructureTableValue(table);
            table = Math.addExact(table, Integer.BYTES);
        }
        if (offset > ADDRESS_MASK) {
            throw new IndexOutOfBoundsException("Structure offset exceeds supported range: " + offset);
        }
        int size = record ? (int) readStructureTableValue(table) : 0;
        int address;
        if (temporary) {
            dataStackPointer.popInt32(mcodeByteOrder);
            address = addAddress(dataStackPointer.popInt32(mcodeByteOrder), (int) offset);
        } else {
            address = local ? localAddress((int) offset) : DATA_ADDRESS | (int) offset;
        }
        if (record) {
            dataStackPointer.pushInt32(address, mcodeByteOrder);
            dataStackPointer.pushInt32(size, mcodeByteOrder);
        } else {
            pointAddress(address);
        }
    }

    private void pointConstantArray(int width, boolean string) {
        long table = mcodePointer.readUnsignedInt(mcodeByteOrder);
        if (table > ADDRESS_MASK) {
            throw new IndexOutOfBoundsException("Constant array table exceeds supported range: " + table);
        }
        int elements = readMemoryValue((int) table, Short.BYTES);
        long index = Integer.toUnsignedLong(popInteger());
        if (index == 0 || index > elements) {
            throw new IndexOutOfBoundsException("Array index " + index + " outside 1.." + elements);
        }
        long element = table + Short.BYTES + (index - 1) * width;
        if (element > ADDRESS_MASK) {
            throw new IndexOutOfBoundsException("Constant array address exceeds supported range: " + element);
        }
        int address = (int) element;
        if (string) {
            long location = Integer.toUnsignedLong(readMemoryValue(address, Integer.BYTES));
            if (location > ADDRESS_MASK) {
                throw new IndexOutOfBoundsException("Constant string address exceeds supported range: " + location);
            }
            address = (int) location;
        }
        mcodePointer.requireRange(address, string ? 2 * Integer.BYTES : width);
        dataPointer.pointMcode(mcodePointer, address);
    }

    private void pointArray(boolean local, int width) {
        long offset = local ? mcodePointer.readUnsignedWord(mcodeByteOrder)
                : mcodePointer.readUnsignedInt(mcodeByteOrder);
        long elements = local ? mcodePointer.readUnsignedWord(mcodeByteOrder)
                : mcodePointer.readUnsignedInt(mcodeByteOrder);
        long size = width >= 0 ? width : local ? mcodePointer.readUnsignedWord(mcodeByteOrder)
                : mcodePointer.readUnsignedInt(mcodeByteOrder);
        long index = Integer.toUnsignedLong(popInteger());
        if (index == 0 || index > elements) {
            throw new IndexOutOfBoundsException("Array index " + index + " is outside 1.." + elements);
        }
        long address = Math.addExact(offset, Math.multiplyExact(index - 1, size));
        if (address > Integer.MAX_VALUE) {
            throw new IndexOutOfBoundsException("Array address exceeds supported range: " + address);
        }
        if (local) {
            dataPointer.pointStack(returnStackPointer, returnStackPointer.localAddress((int) address));
        } else {
            dataPointer.seek((int) address);
        }
    }

    private void writeDataVariable(int width) {
        int address = readDataAddressFromMcode();
        writeMemoryValue(address, width, popInteger());
    }

    private void writeDataPair(int address, boolean topFirst) {
        int top = dataStackPointer.popInt32(mcodeByteOrder);
        int next = dataStackPointer.popInt32(mcodeByteOrder);
        writeMemoryValue(address, 4, topFirst ? top : next);
        writeMemoryValue(addAddress(address, 4), 4, topFirst ? next : top);
    }

    private long readAccessLong() {
        return ByteBuffer.wrap(readMemory(accessAddress(), Long.BYTES)).order(mcodeByteOrder).getLong();
    }

    private void writeAccessLong(long value) {
        byte[] bytes = ByteBuffer.allocate(Long.BYTES).order(mcodeByteOrder).putLong(value).array();
        writeMemory(accessAddress(), bytes);
    }

    private void adjustAccessInteger(int width, boolean subtract) {
        int address = accessAddress();
        int value = readMemoryValue(address, width);
        int operand = popInteger();
        writeMemoryValue(address, width, subtract ? value - operand : value + operand);
    }

    private void adjustAccessLong(boolean subtract) {
        long value = readAccessLong();
        long high = dataStackPointer.popInt32(mcodeByteOrder);
        long low = Integer.toUnsignedLong(dataStackPointer.popInt32(mcodeByteOrder));
        long operand = (high << 32) | low;
        writeAccessLong(subtract ? value - operand : value + operand);
    }

    private void adjustAccessFloat(boolean subtract) {
        double value = Double.longBitsToDouble(readAccessLong());
        double operand = popFloating();
        writeAccessLong(Double.doubleToRawLongBits(subtract ? value - operand : value + operand));
    }

    private double popFloating() {
        int first = dataStackPointer.popInt32(mcodeByteOrder);
        int second = dataStackPointer.popInt32(mcodeByteOrder);
        int high = mcodeByteOrder == ByteOrder.LITTLE_ENDIAN ? second : first;
        int low = mcodeByteOrder == ByteOrder.LITTLE_ENDIAN ? first : second;
        return Double.longBitsToDouble(((long) high << 32) | Integer.toUnsignedLong(low));
    }

    private void pushFloating(double value) {
        long bits = Double.doubleToRawLongBits(value);
        int high = (int) (bits >>> 32);
        int low = (int) bits;
        dataStackPointer.pushInt32(mcodeByteOrder == ByteOrder.LITTLE_ENDIAN ? high : low, mcodeByteOrder);
        dataStackPointer.pushInt32(mcodeByteOrder == ByteOrder.LITTLE_ENDIAN ? low : high, mcodeByteOrder);
    }

    private void binaryFloating(DoubleBinaryOperator operation) {
        double right = popFloating();
        double left = popFloating();
        pushFloating(operation.applyAsDouble(left, right));
    }

    private void unaryFloating(DoubleUnaryOperator operation) {
        pushFloating(operation.applyAsDouble(popFloating()));
    }

    private void compareFloating(BiPredicate<Double, Double> comparison) {
        double right = popFloating();
        double left = popFloating();
        pushQuad(comparison.test(left, right) ? 1 : 0);
    }

    private void floatingToInteger() {
        double value = popFloating();
        double truncated = value < 0 ? Math.ceil(value) : Math.floor(value);
        if (!Double.isFinite(truncated) || truncated < Integer.MIN_VALUE || truncated > Integer.MAX_VALUE) {
            throw new ArithmeticException("Floating value outside signed 32-bit integer range: " + value);
        }
        pushQuad((int) truncated);
    }

    private void writeLocalVariable(int width) {
        int address = localAddress(mcodePointer.readUnsignedWord(mcodeByteOrder));
        dataStackPointer.popInt32(mcodeByteOrder);
        writeMemoryValue(address, width, dataStackPointer.popInt32(mcodeByteOrder));
    }

    private int readDataAddressFromMcode() {
        long offset = mcodePointer.readUnsignedInt(mcodeByteOrder);
        if (offset > ADDRESS_MASK) {
            throw new IndexOutOfBoundsException("Data address exceeds supported range: " + offset);
        }
        return DATA_ADDRESS | (int) offset;
    }

    private void readDataVariable(int width) {
        pushQuad(readMemoryValue(readDataAddressFromMcode(), width));
    }

    private void readDataPair(int address, boolean reverse) {
        int first = readMemoryValue(address, 4);
        int second = readMemoryValue(addAddress(address, 4), 4);
        dataStackPointer.pushInt32(reverse ? second : first, mcodeByteOrder);
        dataStackPointer.pushInt32(reverse ? first : second, mcodeByteOrder);
    }

    private void readStringVariable(int start) {
        long length = Integer.toUnsignedLong(readMemoryValue(start, 4));
        long margin = Integer.toUnsignedLong(readMemoryValue(addAddress(start, 4), 4));
        if (length > Integer.MAX_VALUE || margin > Integer.MAX_VALUE) {
            throw new IllegalStateException("String variable metadata exceeds supported range");
        }
        int address = addAddress(addAddress(start, 8), (int) margin);
        dataStackPointer.pushInt32(address, mcodeByteOrder);
        dataStackPointer.pushInt32((int) length, mcodeByteOrder);
    }

    private void readLocalVariable(int width) {
        pushQuad(readMemoryValue(readLocalAddressFromMcode(), width));
    }

    private int readLocalAddressFromMcode() {
        return localAddress(mcodePointer.readUnsignedWord(mcodeByteOrder));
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

    private void conditionalExit(boolean exitOnNonzero, Integer exitValue) {
        int condition = popInteger();
        int frameSlots = mcodePointer.readUnsignedWord(mcodeByteOrder);
        if ((condition != 0) == exitOnNonzero) {
            if (exitValue != null) {
                pushQuad(exitValue);
            }
            exitFrame(frameSlots);
        }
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

    private void pushQuadLiteral() {
        int fraction = (int) mcodePointer.readUnsignedInt(mcodeByteOrder);
        int integer = (int) mcodePointer.readUnsignedInt(mcodeByteOrder);
        dataStackPointer.pushInt32(integer, mcodeByteOrder);
        dataStackPointer.pushInt32(fraction, mcodeByteOrder);
    }

    private void pushStringLiteral(boolean odd) {
        int length = mcodePointer.readUnsignedWord(mcodeByteOrder);
        dataStackPointer.pushInt32(mcodePointer.position(), mcodeByteOrder);
        dataStackPointer.pushInt32(length, mcodeByteOrder);
        mcodePointer.seek(Math.addExact(mcodePointer.position(), length + (odd ? 1 : 0)));
    }

    private void splitStringInfo() {
        int length = dataStackPointer.popInt32(mcodeByteOrder);
        int address = dataStackPointer.popInt32(mcodeByteOrder);
        pushQuad(address);
        pushQuad(length);
    }

    private void shiftStackValue(boolean right) {
        int count = popInteger() & 0xffff;
        if (count >= Integer.SIZE) {
            throw new IllegalArgumentException("Shift count outside defined 32-bit range: " + count);
        }
        int value = dataStackPointer.peekInt32(1, mcodeByteOrder);
        dataStackPointer.setInt32(1, right ? value >>> count : value << count, mcodeByteOrder);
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

    private void loadMemoryValue(int width) {
        int address = dataStackPointer.peekInt32(1, mcodeByteOrder);
        dataStackPointer.setInt32(1, readMemoryValue(address, width), mcodeByteOrder);
    }

    private void storeMemoryValue(int width) {
        int address = popInteger();
        int value = popInteger();
        writeMemoryValue(address, width, value);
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

    private int checkedStringCapacity(long capacity) {
        if (capacity > Integer.MAX_VALUE) {
            throw new IndexOutOfBoundsException("String capacity exceeds supported range");
        }
        return (int) capacity;
    }

    private void writeStringInstance(boolean local, boolean fixed) {
        int address = local ? localAddress(mcodePointer.readUnsignedWord(mcodeByteOrder))
                : DATA_ADDRESS | readAddressOffset();
        int capacity = local ? mcodePointer.readUnsignedWord(mcodeByteOrder)
                : checkedStringCapacity(mcodePointer.readUnsignedInt(mcodeByteOrder));
        storeStringInstance(address, capacity, fixed);
    }

    private void popStringVariable(boolean fixed) {
        int capacity = checkedStringCapacity(mcodePointer.readUnsignedInt(mcodeByteOrder));
        storeStringInstance(accessAddress(), capacity, fixed);
    }

    private void storeStringDescriptor() {
        int capacity = checkedStringCapacity(Integer.toUnsignedLong(dataStackPointer.popInt32(mcodeByteOrder)));
        int address = dataStackPointer.popInt32(mcodeByteOrder);
        storeStringInstance(address, capacity, false);
    }

    private void storeStringInstance(int address, int capacity, boolean fixed) {
        int length = dataStackPointer.popInt32(mcodeByteOrder);
        int source = dataStackPointer.popInt32(mcodeByteOrder);
        byte[] content = readMemory(source, length);
        int fitted = tailLimitedLength(content, capacity);
        if (fixed) {
            byte[] target = readMemory(address, capacity);
            Arrays.fill(target, (byte) ' ');
            System.arraycopy(content, 0, target, 0, fitted);
            writeMemory(address, target);
        } else {
            writeMemory(addAddress(address, 8), Arrays.copyOf(content, fitted));
            writeMemoryValue(address, 4, fitted);
            writeMemoryValue(addAddress(address, 4), 4, 0);
        }
    }

    private static int tailLimitedLength(byte[] bytes, int limit) {
        int length = bytes.length;
        while (length > limit) {
            // C limitTail keeps its original end pointer while reducing length.
            length -= lastCharacterWidth(bytes, bytes.length, length);
        }
        return length;
    }

    private static int lastCharacterWidth(byte[] bytes, int end, int length) {
        int position = end - 2;
        int leadBytes = 0;
        while (length >= 2 && isLeadByte(Byte.toUnsignedInt(bytes[position]))) {
            position--;
            length--;
            leadBytes++;
        }
        return 1 + (leadBytes & 1);
    }

    private void limitString(boolean head) {
        long limit = Integer.toUnsignedLong(popInteger());
        long original = Integer.toUnsignedLong(dataStackPointer.peekInt32(0, mcodeByteOrder));
        int deleted = 0;
        if (original > limit) {
            int length = checkedStringCapacity(original);
            int address = dataStackPointer.peekInt32(1, mcodeByteOrder);
            byte[] bytes = readMemory(address, length);
            if (head) {
                while (length - deleted > limit) {
                    deleted += isLeadByte(Byte.toUnsignedInt(bytes[deleted])) && length - deleted >= 2 ? 2 : 1;
                }
                dataStackPointer.setInt32(1, addAddress(address, deleted), mcodeByteOrder);
            } else {
                deleted = length - tailLimitedLength(bytes, (int) limit);
            }
            dataStackPointer.setInt32(0, length - deleted, mcodeByteOrder);
        }
        pushQuad(deleted == 0 ? 0 : 1);
    }

    private int accessAddress() {
        int region = dataPointer.pointsToMcode() ? 0 : dataPointer.stack() == null ? DATA_ADDRESS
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

    private void clearStringInstance() {
        dataStackPointer.popInt32(mcodeByteOrder);
        int address = dataStackPointer.popInt32(mcodeByteOrder);
        writeMemoryValue(address, 4, 0);
        writeMemoryValue(addAddress(address, 4), 4, 0);
    }

    private void testStringEmpty(boolean nonempty) {
        int length = dataStackPointer.popInt32(mcodeByteOrder);
        dataStackPointer.popInt32(mcodeByteOrder);
        pushQuad((length != 0) == nonempty ? 1 : 0);
    }

    private void clearFixedString() {
        long length = Integer.toUnsignedLong(dataStackPointer.popInt32(mcodeByteOrder));
        int address = dataStackPointer.popInt32(mcodeByteOrder);
        if (length > Integer.MAX_VALUE) {
            throw new IndexOutOfBoundsException("String capacity exceeds supported range");
        }
        byte[] bytes = readMemory(address, (int) length);
        Arrays.fill(bytes, (byte) ' ');
        writeMemory(address, bytes);
    }

    private void readStringInstance() {
        dataStackPointer.popInt32(mcodeByteOrder);
        int address = dataStackPointer.popInt32(mcodeByteOrder);
        int length = readMemoryValue(address, 4);
        int margin = readMemoryValue(addAddress(address, 4), 4);
        dataStackPointer.pushInt32(addAddress(address, Math.addExact(8, margin)), mcodeByteOrder);
        dataStackPointer.pushInt32(length, mcodeByteOrder);
    }

    private void stringRemainingCapacity(boolean indirect) {
        long capacity = indirect ? stringInfoCapacity() : mcodePointer.readUnsignedInt(mcodeByteOrder);
        if (capacity > Integer.MAX_VALUE) {
            throw new IndexOutOfBoundsException("String capacity exceeds supported range");
        }
        pushQuad(remainingCapacity(indirect ? stringInfoAddress() : accessAddress(), (int) capacity));
    }

    private void stringLeftMargin(boolean indirect) {
        if (!indirect) {
            mcodePointer.readUnsignedInt(mcodeByteOrder);
        }
        int address = indirect ? stringInfoAddress() : accessAddress();
        pushQuad(readMemoryValue(addAddress(address, 4), 4));
    }

    private byte[] popCharacter(boolean unicode) {
        dataStackPointer.popInt32(mcodeByteOrder);
        int character = dataStackPointer.popInt32(mcodeByteOrder) & 0xffff;
        return unicode ? new byte[] { (byte) character, (byte) (character >>> 8) }
                : character > 255 ? new byte[] { (byte) (character >>> 8), (byte) character }
                : new byte[] { (byte) character };
    }

    private void appendCharacter(boolean indirect) {
        appendCharacter(indirect, false);
    }

    private void appendCharacter(boolean indirect, boolean unicode) {
        int capacity = indirect ? stringInfoCapacity()
                : checkedStringCapacity(mcodePointer.readUnsignedInt(mcodeByteOrder));
        int address = indirect ? stringInfoAddress() : accessAddress();
        byte[] bytes = popCharacter(unicode);
        int available = remainingCapacity(address, capacity);
        if (available >= bytes.length) {
            int length = readMemoryValue(address, 4);
            int margin = readMemoryValue(addAddress(address, 4), 4);
            writeMemory(addAddress(address, Math.addExact(8, Math.addExact(margin, length))), bytes);
            writeMemoryValue(address, 4, Math.addExact(length, bytes.length));
        }
    }

    private void prependCharacter(boolean indirect) {
        prependCharacter(indirect, false);
    }

    private void prependCharacter(boolean indirect, boolean unicode) {
        if (!indirect) {
            mcodePointer.readUnsignedInt(mcodeByteOrder);
        }
        int address = indirect ? stringInfoAddress() : accessAddress();
        byte[] bytes = popCharacter(unicode);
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

    private void appendString(boolean indirect) {
        appendString(indirect, false);
    }

    private void appendString(boolean indirect, boolean unicode) {
        int capacity = indirect ? stringInfoCapacity()
                : checkedStringCapacity(mcodePointer.readUnsignedInt(mcodeByteOrder));
        int address = indirect ? stringInfoAddress() : accessAddress();
        int length = dataStackPointer.popInt32(mcodeByteOrder);
        int source = dataStackPointer.popInt32(mcodeByteOrder);
        int available = remainingCapacity(address, capacity);
        if (length == 0 || available == 0) {
            return;
        }
        int readable = unicode ? unicodeLimitedLength(Integer.toUnsignedLong(length), available) : length;
        if (unicode && readable == 0) {
            return;
        }
        byte[] bytes = readMemory(source, readable);
        int fitted = unicode ? bytes.length : tailLimitedLength(bytes, available);
        int current = readMemoryValue(address, 4);
        int margin = readMemoryValue(addAddress(address, 4), 4);
        writeMemory(addAddress(address, Math.addExact(8, Math.addExact(current, margin))),
                Arrays.copyOf(bytes, fitted));
        writeMemoryValue(address, 4, Math.addExact(current, fitted));
    }

    private void prependString(boolean indirect) {
        prependString(indirect, false);
    }

    private void prependString(boolean indirect, boolean unicode) {
        if (!indirect) {
            mcodePointer.readUnsignedInt(mcodeByteOrder);
        }
        int address = indirect ? stringInfoAddress() : accessAddress();
        int length = dataStackPointer.popInt32(mcodeByteOrder);
        int source = dataStackPointer.popInt32(mcodeByteOrder);
        int margin = readMemoryValue(addAddress(address, 4), 4);
        if (margin < 0) {
            throw new IndexOutOfBoundsException("Invalid string instance margin");
        }
        if (length == 0 || margin == 0) {
            return;
        }
        int deleted = unicode ? length - unicodeLimitedLength(length, margin) : 0;
        byte[] bytes = readMemory(addAddress(source, deleted), length - deleted);
        while (!unicode && length - deleted > margin) {
            deleted += isLeadByte(Byte.toUnsignedInt(bytes[deleted])) && length - deleted >= 2 ? 2 : 1;
        }
        int fitted = length - deleted;
        int current = readMemoryValue(address, 4);
        if (current < 0) {
            throw new IndexOutOfBoundsException("Invalid string instance length");
        }
        writeMemory(addAddress(address, Math.addExact(8, margin - fitted)),
                unicode ? bytes : Arrays.copyOfRange(bytes, deleted, length));
        writeMemoryValue(address, 4, Math.addExact(current, fitted));
        writeMemoryValue(addAddress(address, 4), 4, margin - fitted);
    }

    private void fillStringSpaces(boolean indirect) {
        int capacity = indirect ? stringInfoCapacity()
                : checkedStringCapacity(mcodePointer.readUnsignedInt(mcodeByteOrder));
        int address = indirect ? stringInfoAddress() : accessAddress();
        int length = readMemoryValue(address, 4);
        int margin = readMemoryValue(addAddress(address, 4), 4);
        remainingCapacity(address, capacity);
        byte[] bytes = readMemory(addAddress(address, 8), capacity);
        Arrays.fill(bytes, 0, margin, (byte) ' ');
        Arrays.fill(bytes, margin + length, capacity, (byte) ' ');
        writeMemory(addAddress(address, 8), bytes);
        writeMemoryValue(address, 4, capacity);
        writeMemoryValue(addAddress(address, 4), 4, 0);
    }

    private void alignString(boolean indirect, boolean right, boolean partial) {
        long capacity = indirect ? (right ? stringInfoCapacity() : 0)
                : mcodePointer.readUnsignedInt(mcodeByteOrder);
        int address = indirect ? stringInfoAddress() : accessAddress();
        long requested = partial ? Integer.toUnsignedLong(popInteger()) : Long.MAX_VALUE;
        if (requested == 0) {
            return;
        }
        int length = readMemoryValue(address, 4);
        int margin = readMemoryValue(addAddress(address, 4), 4);
        int available = right ? remainingCapacity(address, checkedStringCapacity(capacity)) : margin;
        if (length < 0 || margin < 0) {
            throw new IndexOutOfBoundsException("Invalid string instance length or margin");
        }
        int shift = (int) Math.min(requested, available);
        if (shift == 0) {
            return;
        }
        int nextMargin = right ? Math.addExact(margin, shift) : margin - shift;
        byte[] bytes = readMemory(addAddress(address, Math.addExact(8, margin)), length);
        writeMemory(addAddress(address, Math.addExact(8, nextMargin)), bytes);
        writeMemoryValue(addAddress(address, 4), 4, nextMargin);
    }

    private void setStringHeader(boolean indirect, boolean margin) {
        if (!indirect) {
            mcodePointer.readUnsignedInt(mcodeByteOrder);
        }
        int address = indirect ? stringInfoAddress() : accessAddress();
        writeMemoryValue(margin ? addAddress(address, 4) : address, 4, popInteger());
    }

    private void uppercaseString(boolean indirect) {
        if (!indirect) {
            mcodePointer.readUnsignedInt(mcodeByteOrder);
        }
        int address = indirect ? stringInfoAddress() : accessAddress();
        int length = readMemoryValue(address, 4);
        int margin = readMemoryValue(addAddress(address, 4), 4);
        if (length < 0 || margin < 0) {
            throw new IndexOutOfBoundsException("Invalid string instance length or margin");
        }
        int start = addAddress(address, Math.addExact(8, margin));
        byte[] bytes = readMemory(start, length);
        for (int i = 0; i < bytes.length; i++) {
            int value = Byte.toUnsignedInt(bytes[i]);
            if (isLeadByte(value) && i + 1 < bytes.length) {
                int pair = (value << 8) | Byte.toUnsignedInt(bytes[i + 1]);
                pair = uppercaseCharacter(pair);
                bytes[i] = (byte) (pair >>> 8);
                bytes[i + 1] = (byte) pair;
                i++;
            } else {
                bytes[i] = (byte) uppercaseCharacter(value);
            }
        }
        writeMemory(start, bytes);
    }

    private void splitString(int storage, boolean characters) {
        long position = Integer.toUnsignedLong(popInteger());
        StringVariable variable = selectedStringVariable(storage);
        cutString(variable, storage, false, characters, true, true, position == 0 ? 0 : position - 1);
        if (position != 0) {
            cutString(stringVariableAt(storage, variable.header()), storage, false, characters, false, false, 1);
        }
    }

    // Storage: instance (0), address/length variable (1), instance information (2), or stack descriptor (3).
    private void cutString(int storage, boolean right, boolean characters, boolean multiple, boolean extract) {
        long requested = multiple ? Integer.toUnsignedLong(popInteger()) : 1;
        cutString(storage, right, characters, multiple, extract, requested);
    }

    private record StringVariable(int header, int length, int position, int address) { }

    private StringVariable selectedStringVariable(int storage) {
        int header = storage == 3 ? DATA_STACK_ADDRESS | dataStackPointer.localAddress(0)
                : storage == 2 ? stringInfoAddress() : accessAddress();
        return stringVariableAt(storage, header);
    }

    private StringVariable stringVariableAt(int storage, int header) {
        int length = checkedStringCapacity(Integer.toUnsignedLong(readMemoryValue(header, 4)));
        int position = readMemoryValue(addAddress(header, 4), 4);
        if (storage != 1 && storage != 3 && position < 0) {
            throw new IndexOutOfBoundsException("Invalid string instance margin");
        }
        int address = storage == 1 || storage == 3 ? position : addAddress(header, Math.addExact(8, position));
        return new StringVariable(header, length, position, address);
    }

    private static int characterBytes(byte[] bytes, boolean right, long requested) {
        int count = 0;
        while (requested-- != 0 && count < bytes.length) {
            count += right ? lastCharacterWidth(bytes, bytes.length - count, bytes.length - count)
                    : isLeadByte(Byte.toUnsignedInt(bytes[count])) && bytes.length - count >= 2 ? 2 : 1;
        }
        return count;
    }

    private void cutString(int storage, boolean right, boolean characters, boolean multiple, boolean extract,
            long requested) {
        cutString(selectedStringVariable(storage), storage, right, characters, multiple, extract, requested);
    }

    private void cutString(StringVariable variable, int storage, boolean right, boolean characters, boolean multiple,
            boolean extract, long requested) {
        int header = variable.header();
        int length = variable.length();
        int position = variable.position();
        int address = variable.address();
        byte[] bytes = characters && requested != 0 && length != 0 ? readMemory(address, length) : null;
        int count = bytes == null ? (int) Math.min(requested, length) : characterBytes(bytes, right, requested);
        if (extract) {
            int extracted = right ? addAddress(address, length - count) : address;
            if (multiple) {
                dataStackPointer.pushInt32(extracted, mcodeByteOrder);
                dataStackPointer.pushInt32(count, mcodeByteOrder);
            } else {
                int character = 0;
                if (count != 0) {
                    byte[] value = readMemory(extracted, count);
                    character = Byte.toUnsignedInt(value[0]);
                    if (count == 2) {
                        character = (character << 8) | Byte.toUnsignedInt(value[1]);
                    }
                }
                pushQuad(character);
            }
        }
        if (count != 0) {
            writeMemoryValue(header, 4, length - count);
            if (!right) {
                writeMemoryValue(addAddress(header, 4), 4,
                        storage == 1 || storage == 3 ? addAddress(position, count) : Math.addExact(position, count));
            }
        }
    }

    private static boolean isStringSpace(int value, int width) {
        return width == 1 ? value <= 0x20 || value == 0x2c
                : value == 0x8140 || value == 0x8143 || value == 0x8141;
    }

    private static int countStringRun(byte[] bytes, int start, int end, boolean right, boolean spaces,
            boolean separators) {
        int count = 0;
        while (start < end) {
            int width = right ? lastCharacterWidth(bytes, end, end - start)
                    : isLeadByte(Byte.toUnsignedInt(bytes[start])) && end - start >= 2 ? 2 : 1;
            int index = right ? end - width : start;
            int value = Byte.toUnsignedInt(bytes[index]);
            if (width == 2) {
                value = (value << 8) | Byte.toUnsignedInt(bytes[index + 1]);
            }
            if ((separators ? isSpaceOrSeparator(value) != 0 : isStringSpace(value, width)) != spaces) {
                break;
            }
            count += width;
            if (right) {
                end -= width;
            } else {
                start += width;
            }
        }
        return count;
    }

    private void trimStringSpaces(int storage, boolean right, boolean word) {
        StringVariable variable = selectedStringVariable(storage);
        byte[] bytes = readMemory(variable.address(), variable.length());
        int spaces = countStringRun(bytes, 0, bytes.length, right, true, false);
        cutString(storage, right, false, true, false, spaces);
        if (word) {
            int count = countStringRun(bytes, spaces, bytes.length, false, false, false);
            cutString(storage, false, false, true, true, count);
        }
    }

    private void trimStackStringSpaces(boolean right, boolean word, boolean mind) {
        StringVariable variable = selectedStringVariable(3);
        byte[] bytes = readMemory(variable.address(), variable.length());
        int spaces = countStringRun(bytes, 0, bytes.length, right, true, false);
        if (!right && bytes.length - spaces >= 2 && characterValue(bytes, spaces, 2) == 0x81a6) {
            spaces = bytes.length;
        }
        cutString(3, right, false, true, false, spaces);
        if (word) {
            int count = countStringRun(bytes, spaces, bytes.length, false, false, mind);
            if (mind && count == 0 && spaces < bytes.length) {
                int width = isLeadByte(Byte.toUnsignedInt(bytes[spaces])) && bytes.length - spaces >= 2 ? 2 : 1;
                // A leading Mind separator is returned without consuming it.
                dataStackPointer.pushInt32(addAddress(variable.address(), spaces), mcodeByteOrder);
                dataStackPointer.pushInt32(width, mcodeByteOrder);
            } else {
                cutString(3, false, false, true, true, count);
            }
        }
    }

    private byte[] readStringBytes(boolean retain) {
        int length = checkedStringCapacity(Integer.toUnsignedLong(dataStackPointer.peekInt32(0, mcodeByteOrder)));
        int address = dataStackPointer.peekInt32(1, mcodeByteOrder);
        if (!retain) {
            dataStackPointer.moveSlots(2);
        }
        return readMemory(address, length);
    }

    private void countStringCharacters() {
        byte[] bytes = readStringBytes(false);
        int count = 0;
        for (int index = 0; index < bytes.length; count++) {
            index += isLeadByte(Byte.toUnsignedInt(bytes[index])) && bytes.length - index >= 2 ? 2 : 1;
        }
        pushQuad(count);
    }

    private void stringCharacter(boolean right, boolean characters, boolean indexed) {
        stringCharacter(right, characters, indexed, false);
    }

    private void stringCharacter(boolean right, boolean characters, boolean indexed, boolean retain) {
        long position = indexed ? Integer.toUnsignedLong(popInteger()) : 1;
        byte[] bytes = readStringBytes(retain);
        int skipped = position == 0 ? bytes.length : characterBytes(bytes, right, position - 1);
        if (skipped == bytes.length) {
            pushQuad(0);
            return;
        }
        int width = !characters ? 1 : right
                ? lastCharacterWidth(bytes, bytes.length - skipped, bytes.length - skipped)
                : isLeadByte(Byte.toUnsignedInt(bytes[skipped])) && bytes.length - skipped >= 2 ? 2 : 1;
        int index = right ? bytes.length - skipped - width : skipped;
        int value = Byte.toUnsignedInt(bytes[index]);
        if (width == 2) {
            value = (value << 8) | Byte.toUnsignedInt(bytes[index + 1]);
        }
        pushQuad(value);
    }

    private void takeStringCharacters(boolean right) {
        takeStringCharacters(right, true, false);
    }

    private void stringDifference(int mode, boolean slice) {
        long newLength = Integer.toUnsignedLong(dataStackPointer.popInt32(mcodeByteOrder));
        int next = dataStackPointer.popInt32(mcodeByteOrder);
        long oldLength = Integer.toUnsignedLong(dataStackPointer.peekInt32(0, mcodeByteOrder));
        int original = dataStackPointer.peekInt32(1, mcodeByteOrder);
        if ((next & ~ADDRESS_MASK) != (original & ~ADDRESS_MASK)) {
            throw new IllegalArgumentException("String difference requires addresses in the same memory region");
        }
        int oldEnd = mode == 0 ? original : addAddress(original, checkedStringCapacity(oldLength));
        int newEnd = mode == 1 ? addAddress(next, checkedStringCapacity(newLength)) : next;
        int difference = Math.max(0, mode == 0 ? (newEnd & ADDRESS_MASK) - (oldEnd & ADDRESS_MASK)
                : (oldEnd & ADDRESS_MASK) - (newEnd & ADDRESS_MASK));
        dataStackPointer.setInt32(1, slice ? (mode == 0 ? original : newEnd) : difference, mcodeByteOrder);
        dataStackPointer.setInt32(0, slice ? difference : 0, mcodeByteOrder);
    }

    private void takeStringCharacters(boolean right, boolean characters, boolean retain) {
        long requested = Integer.toUnsignedLong(popInteger());
        int length = checkedStringCapacity(Integer.toUnsignedLong(dataStackPointer.peekInt32(0, mcodeByteOrder)));
        int address = dataStackPointer.peekInt32(1, mcodeByteOrder);
        if (!retain) {
            dataStackPointer.moveSlots(2);
        }
        int count = !characters ? (int) Math.min(requested, length)
                : requested == 0 ? 0 : characterBytes(readMemory(address, length), right, requested);
        dataStackPointer.pushInt32(right ? addAddress(address, length - count) : address, mcodeByteOrder);
        dataStackPointer.pushInt32(count, mcodeByteOrder);
    }

    private static int characterValue(byte[] bytes, int index, int width) {
        int value = Byte.toUnsignedInt(bytes[index]);
        return width == 2 ? (value << 8) | Byte.toUnsignedInt(bytes[index + 1]) : value;
    }

    private void searchStringCharacter(boolean right, boolean characters) {
        searchStringCharacter(right, characters, false);
    }

    private void searchStringCharacter(boolean right, boolean characters, boolean retain) {
        int target = popInteger() & (characters ? 0xffff : 0xff);
        long length = Integer.toUnsignedLong(dataStackPointer.peekInt32(0, mcodeByteOrder));
        int address = dataStackPointer.peekInt32(1, mcodeByteOrder);
        if (!retain) {
            dataStackPointer.moveSlots(2);
        }
        int result = 0;
        // C stops at the first match without reading the unused declared range.
        for (int index = 0, position = 1; index < length; position++) {
            int actual = right ? checkedStringCapacity(length - index - 1) : index;
            int value = readMemoryValue(addAddress(address, actual), 1);
            int width = characters && isLeadByte(value) && length - index >= 2 ? 2 : 1;
            if (width == 2) {
                value = (value << 8) | readMemoryValue(addAddress(address, Math.addExact(actual, 1)), 1);
            }
            if (value == target) {
                result = position;
                break;
            }
            index = Math.addExact(index, width);
        }
        pushQuad(result);
    }

    private void searchString(boolean rawBytes) {
        searchString(rawBytes, false);
    }

    private void searchString(boolean rawBytes, boolean retain) {
        long keyLength = Integer.toUnsignedLong(dataStackPointer.popInt32(mcodeByteOrder));
        int keyAddress = dataStackPointer.popInt32(mcodeByteOrder);
        long length = Integer.toUnsignedLong(dataStackPointer.peekInt32(0, mcodeByteOrder));
        int address = dataStackPointer.peekInt32(1, mcodeByteOrder);
        if (!retain) {
            dataStackPointer.moveSlots(2);
        }
        int result = 0;
        if (keyLength != 0 && length != 0) {
            int keyCharacter = readMemoryValue(keyAddress, 1);
            int keyWidth = !rawBytes && isLeadByte(keyCharacter) && keyLength >= 2 ? 2 : 1;
            if (keyWidth == 2) {
                keyCharacter = (keyCharacter << 8) | readMemoryValue(addAddress(keyAddress, 1), 1);
            }
            for (int index = 0, position = 1; index < length
                    && (rawBytes || length - index >= keyLength); position++) {
                int value = readMemoryValue(addAddress(address, index), 1);
                int width = !rawBytes && isLeadByte(value) && length - index >= 2 ? 2 : 1;
                if (width == 2 && keyWidth == 2) {
                    value = (value << 8) | readMemoryValue(addAddress(address, Math.addExact(index, 1)), 1);
                }
                boolean matched = width == keyWidth && value == keyCharacter;
                for (int offset = 0; matched && offset < keyLength; offset = Math.addExact(offset, 1)) {
                    matched = readMemoryValue(addAddress(address, Math.addExact(index, offset)), 1)
                            == readMemoryValue(addAddress(keyAddress, offset), 1);
                }
                if (matched) {
                    result = position;
                    if (!rawBytes) {
                        int end = Math.addExact(index, checkedStringCapacity(keyLength));
                        searchRemainderAddress = addAddress(address, end);
                        searchRemainderLength = (int) (length - end);
                    }
                    break;
                }
                index = Math.addExact(index, width);
            }
        }
        pushQuad(result);
    }

    private void compareStrings(boolean characters, boolean equality, boolean filename) {
        byte[] right = readStringBytes(false);
        byte[] left = readStringBytes(false);
        int compared = 0;
        if (!characters) {
            compared = Arrays.compareUnsigned(left, right);
        } else {
            int a = 0;
            int b = 0;
            while (a < left.length && b < right.length) {
                int widthA = isLeadByte(Byte.toUnsignedInt(left[a])) && left.length - a >= 2 ? 2 : 1;
                int widthB = isLeadByte(Byte.toUnsignedInt(right[b])) && right.length - b >= 2 ? 2 : 1;
                int ca = characterValue(left, a, widthA);
                int cb = characterValue(right, b, widthB);
                if (filename) {
                    ca = widthA == 1 && ca >= 'a' && ca <= 'z' ? ca - 32 : ca;
                    cb = widthB == 1 && cb >= 'a' && cb <= 'z' ? cb - 32 : cb;
                }
                compared = Integer.compare(ca, cb);
                if (compared != 0) {
                    break;
                }
                a += widthA;
                b += widthB;
            }
            if (compared == 0) {
                compared = Integer.compare(left.length - a, right.length - b);
            }
        }
        pushQuad(equality ? (compared == 0 ? 1 : 0) : compared == 0 ? 0 : compared < 0 ? 1 : 2);
    }

    private void transformInteger(IntUnaryOperator operation) {
        int value = dataStackPointer.peekInt32(1, mcodeByteOrder);
        dataStackPointer.setInt32(1, operation.applyAsInt(value), mcodeByteOrder);
    }

    private void stringByteLength(boolean retain) {
        int length = dataStackPointer.peekInt32(0, mcodeByteOrder);
        if (retain) {
            pushQuad(length);
        } else {
            dataStackPointer.setInt32(1, length, mcodeByteOrder);
            dataStackPointer.setInt32(0, 0, mcodeByteOrder);
        }
    }

    private void decreaseStringSize() {
        long requested = Integer.toUnsignedLong(popInteger());
        long length = Integer.toUnsignedLong(dataStackPointer.peekInt32(0, mcodeByteOrder));
        dataStackPointer.setInt32(0, (int) (length - Math.min(length, requested)), mcodeByteOrder);
    }

    private void stackStringEmpty(boolean nonempty) {
        int length = dataStackPointer.peekInt32(0, mcodeByteOrder);
        pushQuad((length != 0) == nonempty ? 1 : 0);
    }

    private static int convertJis(int value, boolean toSjis) {
        int character = value & 0xffff;
        if (character <= 255) {
            return value;
        }
        int high = character >>> 8;
        int low = character & 0xff;
        if (toSjis) {
            low = (low + 0x1f) & 0xff;
            if ((high & 1) == 0) {
                high = ((high >>> 1) - 1) & 0xff;
                low = (low + 0x5e) & 0xff;
            } else {
                high >>>= 1;
            }
            if (low >= 0x7f) {
                low = (low + 1) & 0xff;
            }
            high = (high + 0x71) & 0xff;
            if (high >= 0xa0) {
                high = (high + 0x40) & 0xff;
            }
        } else {
            high = (high - (high >= 0xe0 ? 0x40 : 0) - 0x70) & 0xff;
            if ((low & 0x80) != 0) {
                low--;
            }
            high = (high << 1) & 0xff;
            if (low >= 0x9e) {
                low -= 0x5e;
            } else {
                high = (high - 1) & 0xff;
            }
            low = (low - 0x1f) & 0xff;
        }
        return (high << 8) | low;
    }

    private static int uppercaseCharacter(int value) {
        return value >= 'a' && value <= 'z' ? value - 32
                : value >= 0x8281 && value <= 0x829a ? value - 0x21 : value;
    }

    private void characterToNumber(boolean hexadecimal) {
        int value = dataStackPointer.peekInt32(1, mcodeByteOrder) & 0xffff;
        int result = value >= '0' && value <= '9' ? value - '0'
                : value >= 0x824f && value <= 0x8258 ? value - 0x824f : -1;
        if (result < 0 && hexadecimal) {
            result = value >= 'A' && value <= 'F' ? value - 'A' + 10
                    : value >= 'a' && value <= 'f' ? value - 'a' + 10
                    : value >= 0x8260 && value <= 0x8265 ? value - 0x8260 + 10
                    : value >= 0x8281 && value <= 0x8286 ? value - 0x8281 + 10 : -1;
        }
        dataStackPointer.setInt32(1, Math.max(0, result), mcodeByteOrder);
        pushQuad(result >= 0 ? 1 : 0);
    }

    private static final int[] FULLWIDTH_ASCII = {
            0x8140, 0x8149, 0x8168, 0x8194, 0x8190, 0x8193, 0x8195, 0x8166,
            0x8169, 0x816a, 0x8196, 0x817b, 0x8143, 0x817c, 0x8144, 0x815e,
            0x824f, 0x8250, 0x8251, 0x8252, 0x8253, 0x8254, 0x8255, 0x8256,
            0x8257, 0x8258, 0x8146, 0x8147, 0x8183, 0x8181, 0x8184, 0x8148,
            0x8197, 0x8260, 0x8261, 0x8262, 0x8263, 0x8264, 0x8265, 0x8266,
            0x8267, 0x8268, 0x8269, 0x826a, 0x826b, 0x826c, 0x826d, 0x826e,
            0x826f, 0x8270, 0x8271, 0x8272, 0x8273, 0x8274, 0x8275, 0x8276,
            0x8277, 0x8278, 0x8279, 0x816d, 0x818f, 0x816e, 0x814f, 0x8151,
            0x8140, 0x8281, 0x8282, 0x8283, 0x8284, 0x8285, 0x8286, 0x8287,
            0x8288, 0x8289, 0x828a, 0x828b, 0x828c, 0x828d, 0x828e, 0x828f,
            0x8290, 0x8291, 0x8292, 0x8293, 0x8294, 0x8295, 0x8296, 0x8297,
            0x8298, 0x8299, 0x829a, 0x816f, 0x8162, 0x8170, 0x8150
    };
    private static final int[] FULLWIDTH_KANA = {
            0x8140, 0x8142, 0x8175, 0x8176, 0x8141, 0x8145, 0x8392, 0x8340,
            0x8342, 0x8344, 0x8346, 0x8348, 0x8383, 0x8385, 0x8387, 0x8362,
            0x815b, 0x8341, 0x8343, 0x8345, 0x8347, 0x8349, 0x834a, 0x834c,
            0x834e, 0x8350, 0x8352, 0x8354, 0x8356, 0x8358, 0x835a, 0x835c,
            0x835e, 0x8360, 0x8363, 0x8365, 0x8367, 0x8369, 0x836a, 0x836b,
            0x836c, 0x836d, 0x836e, 0x8371, 0x8374, 0x8377, 0x837a, 0x837d,
            0x837e, 0x8380, 0x8381, 0x8382, 0x8384, 0x8386, 0x8388, 0x8389,
            0x838a, 0x838b, 0x838c, 0x838d, 0x838f, 0x8393, 0x814a, 0x814b
    };

    private static int fullwidthCharacter(int value) {
        int character = value & 0xffff;
        if (character > 255) {
            return value;
        }
        return character >= 0x20 && character <= 0x7e ? FULLWIDTH_ASCII[character - 0x20]
                : character >= 0xa0 && character <= 0xdf ? FULLWIDTH_KANA[character - 0xa0] : character;
    }

    private static int isSpaceOrSeparator(int value) {
        int character = value & 0xffff;
        boolean separator = character > 255
                ? character == 0x8169 || character == 0x816a || character == 0x816d
                        || character == 0x816e || character == 0x8142
                : character == '(' || character == ')' || character == '[' || character == ']' || character == 0xa1;
        return isStringSpace(character, character > 255 ? 2 : 1) || separator ? 1 : 0;
    }

    private int unicodeLimitedLength(long length, long limit) {
        if (length < 0 || limit < 0) {
            throw new IndexOutOfBoundsException("Invalid Unicode string length or limit");
        }
        return checkedStringCapacity(length > limit ? limit & ~1L : length);
    }

    private void unicodeCharacterToString() {
        int position = dataStackPointer.localAddress(4);
        if (mcodeByteOrder == ByteOrder.BIG_ENDIAN) {
            int character = dataStackPointer.peekInt32(1, mcodeByteOrder) & 0xffff;
            dataStackPointer.setInt32(1, ((character << 8) | (character >>> 8)) & 0xffff, mcodeByteOrder);
            position += 2;
        }
        dataStackPointer.pushInt32(DATA_STACK_ADDRESS | position, mcodeByteOrder);
        dataStackPointer.pushInt32(2, mcodeByteOrder);
    }

    private void limitUnicodeString(boolean head) {
        long limit = Integer.toUnsignedLong(popInteger());
        long length = Integer.toUnsignedLong(dataStackPointer.peekInt32(0, mcodeByteOrder));
        if (length > limit) {
            long fitted = limit & ~1L;
            if (head) {
                int address = dataStackPointer.peekInt32(1, mcodeByteOrder);
                dataStackPointer.setInt32(1, addAddress(address, checkedStringCapacity(length - fitted)), mcodeByteOrder);
            }
            dataStackPointer.setInt32(0, (int) fitted, mcodeByteOrder);
        }
        pushQuad(length > limit ? 1 : 0);
    }

    private void storeUnicodeString() {
        long capacity = Integer.toUnsignedLong(dataStackPointer.popInt32(mcodeByteOrder));
        int address = dataStackPointer.popInt32(mcodeByteOrder);
        long length = Integer.toUnsignedLong(dataStackPointer.popInt32(mcodeByteOrder));
        int source = dataStackPointer.popInt32(mcodeByteOrder);
        int fitted = unicodeLimitedLength(length, capacity);
        writeMemoryValue(address, 4, fitted);
        writeMemoryValue(addAddress(address, 4), 4, 0);
        if (fitted != 0) {
            writeMemory(addAddress(address, 8), readMemory(source, fitted));
        }
    }

    private static long unicodeCharacterBytes(long requested) {
        return (requested << 1) & 0xffff_ffffL;
    }

    private int readUnicodeCharacter(int address) {
        return readMemoryValue(address, 1) | (readMemoryValue(addAddress(address, 1), 1) << 8);
    }

    private void cutUnicodeString(int storage, boolean right, boolean multiple, boolean extract) {
        long requested = multiple ? Integer.toUnsignedLong(popInteger()) : 1;
        StringVariable variable = selectedStringVariable(storage);
        long count = multiple ? Math.min(variable.length(), unicodeCharacterBytes(requested))
                : variable.length() >= 2 ? 2 : 0;
        if (extract && !multiple) {
            int address = right ? addAddress(variable.address(), variable.length() - (int) count) : variable.address();
            pushQuad(count == 0 ? 0 : readUnicodeCharacter(address));
        }
        cutString(variable, storage, right, false, true, extract && multiple, count);
    }

    private void splitUnicodeString(int storage) {
        long position = Integer.toUnsignedLong(popInteger());
        StringVariable variable = selectedStringVariable(storage);
        long count = position == 0 || variable.length() < 2 ? 0
                : Math.min(variable.length(), unicodeCharacterBytes(position - 1));
        cutString(variable, storage, false, false, true, true, count);
        if (position != 0) {
            StringVariable remaining = stringVariableAt(storage, variable.header());
            if (remaining.length() >= 2) {
                cutString(remaining, storage, false, false, true, false, 2);
            }
        }
    }

    private void unicodeCharacter(boolean right, boolean indexed, boolean retain) {
        long position = indexed ? Integer.toUnsignedLong(popInteger()) : 1;
        long length = Integer.toUnsignedLong(dataStackPointer.peekInt32(0, mcodeByteOrder));
        int address = dataStackPointer.peekInt32(1, mcodeByteOrder);
        if (!retain) {
            dataStackPointer.moveSlots(2);
        }
        long skipped = position == 0 ? length : Math.min(length, unicodeCharacterBytes(position - 1));
        int value = 0;
        if (length - skipped >= 2) {
            long offset = right ? length - skipped - 2 : skipped;
            value = readUnicodeCharacter(addAddress(address, checkedStringCapacity(offset)));
        }
        pushQuad(value);
    }

    private void takeUnicodeString(boolean right, boolean retain) {
        long requested = Integer.toUnsignedLong(popInteger());
        long length = Integer.toUnsignedLong(dataStackPointer.peekInt32(0, mcodeByteOrder));
        int address = dataStackPointer.peekInt32(1, mcodeByteOrder);
        if (!retain) {
            dataStackPointer.moveSlots(2);
        }
        long count = Math.min(length, unicodeCharacterBytes(requested));
        dataStackPointer.pushInt32(right ? addAddress(address, checkedStringCapacity(length - count)) : address,
                mcodeByteOrder);
        dataStackPointer.pushInt32((int) count, mcodeByteOrder);
    }

    private void searchUnicodeCharacter(boolean retain) {
        int target = popInteger() & 0xffff;
        long count = Integer.toUnsignedLong(dataStackPointer.peekInt32(0, mcodeByteOrder)) >>> 1;
        int address = dataStackPointer.peekInt32(1, mcodeByteOrder);
        if (!retain) {
            dataStackPointer.moveSlots(2);
        }
        int result = 0;
        for (int index = 0; index < count; index++) {
            if (readUnicodeCharacter(addAddress(address, Math.multiplyExact(index, 2))) == target) {
                result = index + 1;
                break;
            }
        }
        pushQuad(result);
    }

    private void searchUnicodeString(boolean retain) {
        long keyCount = Integer.toUnsignedLong(dataStackPointer.popInt32(mcodeByteOrder)) >>> 1;
        int key = dataStackPointer.popInt32(mcodeByteOrder);
        long count = Integer.toUnsignedLong(dataStackPointer.peekInt32(0, mcodeByteOrder)) >>> 1;
        int address = dataStackPointer.peekInt32(1, mcodeByteOrder);
        if (!retain) {
            dataStackPointer.moveSlots(2);
        }
        int result = 0;
        if (keyCount != 0 && count != 0) {
            int first = readUnicodeCharacter(key);
            for (int index = 0; count - index >= keyCount; index++) {
                int start = Math.multiplyExact(index, 2);
                boolean matched = readUnicodeCharacter(addAddress(address, start)) == first;
                for (int offset = 0; matched && offset < keyCount * 2; offset++) {
                    matched = readMemoryValue(addAddress(address, Math.addExact(start, offset)), 1)
                            == readMemoryValue(addAddress(key, offset), 1);
                }
                if (matched) {
                    result = index + 1;
                    int end = Math.addExact(start, checkedStringCapacity(keyCount * 2));
                    searchRemainderAddress = addAddress(address, end);
                    searchRemainderLength = (int) ((count - index - keyCount) * 2);
                    break;
                }
            }
        }
        pushQuad(result);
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

    private void maskStackValue(int shift, int mask) {
        int value = dataStackPointer.peekInt32(1, mcodeByteOrder);
        dataStackPointer.setInt32(1, (value >>> shift) & mask, mcodeByteOrder);
    }

    private void applyStackBitwise(IntBinaryOperator operation) {
        int right = popInteger();
        int left = dataStackPointer.peekInt32(1, mcodeByteOrder);
        dataStackPointer.setInt32(1, operation.applyAsInt(left, right), mcodeByteOrder);
    }

    private void ifBranch() {
        dataStackPointer.popInt32(mcodeByteOrder);
        if (dataStackPointer.popInt32(mcodeByteOrder) != 0) {
            mcodePointer.seek(Math.addExact(mcodePointer.position(), Short.BYTES));
        } else {
            mcodePointer.seek(Math.addExact(mcodePointer.position(),
                    mcodePointer.peekSignedWord(mcodeByteOrder)));
        }
    }

    private void notIfBranch() {
        dataStackPointer.popInt32(mcodeByteOrder);
        if (dataStackPointer.popInt32(mcodeByteOrder) != 0) {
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

    private void pushReturnCount(int depth, int adjustment) {
        pushQuad(returnStackPointer.peekInt32(depth, mcodeByteOrder) + adjustment);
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

    private long popSignedQuad() {
        int high = dataStackPointer.popInt32(mcodeByteOrder);
        int low = dataStackPointer.popInt32(mcodeByteOrder);
        return ((long) high << 32) | Integer.toUnsignedLong(low);
    }

    private void displayHex(int value, int width) {
        String text = Integer.toHexString(value).toUpperCase(java.util.Locale.ROOT);
        writeDeviceBytes(1, ("0".repeat(width - text.length()) + text).getBytes(StandardCharsets.US_ASCII));
    }

    private void displayQuad() {
        int fraction = dataStackPointer.popInt32(mcodeByteOrder);
        int integer = dataStackPointer.popInt32(mcodeByteOrder);
        displayHex(integer, 8);
        writeDeviceBytes(1, new byte[] { '|' });
        displayHex(fraction, 8);
    }

    private void displayQuotedString() {
        int length = dataStackPointer.popInt32(mcodeByteOrder);
        int address = dataStackPointer.popInt32(mcodeByteOrder);
        byte[] bytes = readMemory(address, length);
        writeDeviceBytes(1, new byte[] { '"' });
        writeDeviceBytes(1, bytes);
        writeDeviceBytes(1, new byte[] { '"' });
    }

    private void signedQuadToString() {
        // The C quad formatter ignores the declared capacity and clears the header before reading the value.
        dataStackPointer.popInt32(mcodeByteOrder);
        int target = dataStackPointer.popInt32(mcodeByteOrder);
        writeMemoryValue(target, 4, 0);
        writeMemoryValue(addAddress(target, 4), 4, 0);
        byte[] bytes = Long.toString(popSignedQuad()).getBytes(StandardCharsets.US_ASCII);
        int content = addAddress(target, 8);
        writeMemory(content, Arrays.copyOf(bytes, bytes.length + 1));
        writeMemoryValue(target, 4, bytes.length);
        dataStackPointer.pushInt32(content, mcodeByteOrder);
        dataStackPointer.pushInt32(bytes.length, mcodeByteOrder);
    }

    private void pushUtcTime() {
        int seconds = popInteger();
        if (seconds < 0) {
            throw new IllegalArgumentException("GMT32 time is outside the reference CRT range: " + seconds);
        }
        ZonedDateTime time = Instant.ofEpochSecond(seconds).atZone(ZoneOffset.UTC);
        pushQuad(time.getYear());
        pushQuad(time.getMonthValue());
        pushQuad(time.getDayOfMonth());
        pushQuad(time.getDayOfWeek().getValue() % 7);
        pushQuad(time.getHour());
        pushQuad(time.getMinute());
        pushQuad(time.getSecond());
    }

    private void sleepMilliseconds() {
        long milliseconds = Integer.toUnsignedLong(popInteger());
        try {
            do {
                Thread.sleep(milliseconds == 0xffff_ffffL ? Long.MAX_VALUE : milliseconds);
            } while (milliseconds == 0xffff_ffffL);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Dispatcher sleep interrupted", error);
        }
    }

    private void clearSocketSet() {
        dataStackPointer.popInt32(mcodeByteOrder);
        writeMemoryValue(dataStackPointer.popInt32(mcodeByteOrder), 4, 0);
    }

    private void socketSet(boolean query) {
        dataStackPointer.popInt32(mcodeByteOrder);
        int address = dataStackPointer.popInt32(mcodeByteOrder);
        int handle = popInteger();
        long count = Integer.toUnsignedLong(readMemoryValue(address, 4));
        if (!query) {
            // The reference winsock.h appends duplicates and ignores a full set.
            if (count < 64) {
                writeMemoryValue(addAddress(address, 4 + (int) count * 4), 4, handle);
                writeMemoryValue(address, 4, (int) count + 1);
            }
        } else {
            if (count > 64) {
                throw new IllegalArgumentException("Invalid Winsock fd_set count: " + count);
            }
            for (int index = 0; index < count; index++) {
                if (readMemoryValue(addAddress(address, 4 + index * 4), 4) == handle) {
                    pushQuad(1);
                    return;
                }
            }
            pushQuad(0);
        }
    }

    private void parseFloating() {
        int nextVariable = popInteger();
        dataStackPointer.popInt32(mcodeByteOrder);
        int source = dataStackPointer.popInt32(mcodeByteOrder);
        int offset = 0;
        int character = numericCharacter(source, offset);
        while (character == ' ' || character >= '\t' && character <= '\r') {
            character = numericCharacter(source, ++offset);
        }
        int start = offset;
        if (character == '+' || character == '-') {
            offset++;
        }
        int digitsStart = offset;
        offset = numericDigitsEnd(source, offset);
        int digits = offset - digitsStart;
        if (numericCharacter(source, offset) == '.') {
            digitsStart = ++offset;
            offset = numericDigitsEnd(source, offset);
            digits += offset - digitsStart;
        }
        double value = 0;
        if (digits == 0) {
            offset = 0;
        } else {
            character = numericCharacter(source, offset);
            // Legacy strtod accepts D/d exponents, but not C99 hex, infinity or NaN spellings.
            if (character == 'e' || character == 'E' || character == 'd' || character == 'D') {
                int exponent = offset + 1;
                character = numericCharacter(source, exponent);
                if (character == '+' || character == '-') {
                    exponent++;
                }
                int end = numericDigitsEnd(source, exponent);
                if (end > exponent) {
                    offset = end;
                }
            }
            String token = new String(readMemory(addAddress(source, start), offset - start),
                    StandardCharsets.US_ASCII).replace('D', 'E').replace('d', 'e');
            value = Double.parseDouble(token);
            if (value == 0) {
                // Nonzero underflow loses its sign in the reference CRT; an explicit -0 does not.
                for (int index = 0; index < token.length() && token.charAt(index) != 'e'
                        && token.charAt(index) != 'E'; index++) {
                    if (token.charAt(index) >= '1' && token.charAt(index) <= '9') {
                        value = 0.0;
                        break;
                    }
                }
            }
        }
        if (nextVariable != 0) {
            writeMemoryValue(nextVariable, 4, addAddress(source, offset));
        }
        pushFloating(value);
    }

    private int numericCharacter(int source, int offset) {
        return readMemoryValue(addAddress(source, offset), 1);
    }

    private int numericDigitsEnd(int source, int offset) {
        int character = numericCharacter(source, offset);
        while (character >= '0' && character <= '9') {
            character = numericCharacter(source, ++offset);
        }
        return offset;
    }

    private void displayFloating(boolean exponential) {
        int precision = popInteger();
        byte[] bytes = formatFloating(popFloating(), precision, 0, exponential, Integer.MAX_VALUE)
                .getBytes(StandardCharsets.US_ASCII);
        writeDeviceBytes(1, bytes);
    }

    private void floatingToString() {
        boolean exponential = popInteger() != 0;
        int capacity = dataStackPointer.popInt32(mcodeByteOrder);
        int target = dataStackPointer.popInt32(mcodeByteOrder);
        if (capacity <= 0) {
            throw new IllegalArgumentException("Floating string capacity must be positive: " + capacity);
        }
        writeMemoryValue(target, 4, 0);
        writeMemoryValue(addAddress(target, 4), 4, 0);
        int content = addAddress(target, 8);
        int terminator = addAddress(content, capacity - 1);
        readMemory(terminator, 1);
        int precision = popInteger();
        int width = popInteger();
        byte[] bytes = formatFloating(popFloating(), precision, width, exponential, capacity - 1)
                .getBytes(StandardCharsets.US_ASCII);
        writeMemory(content, Arrays.copyOf(bytes, bytes.length + 1));
        writeMemoryValue(terminator, 1, 0);
        writeMemoryValue(target, 4, bytes.length);
        dataStackPointer.pushInt32(content, mcodeByteOrder);
        dataStackPointer.pushInt32(bytes.length, mcodeByteOrder);
    }

    private static String formatFloating(double value, int precision, int width, boolean exponential, int limit) {
        precision = precision < 0 ? 6 : precision;
        long bits = Double.doubleToRawLongBits(value);
        String sign = bits < 0 ? "-" : "";
        String head;
        int zeros;
        int exponent = 0;
        // The reference executable uses the legacy Windows CRT: 17 digits, half-up, three-digit exponents.
        if (Double.isFinite(value)) {
            BigDecimal number = new BigDecimal(Math.abs(value)).round(new MathContext(17, RoundingMode.HALF_UP));
            if (exponential && number.signum() != 0) {
                exponent = number.precision() - number.scale() - 1;
                number = number.movePointLeft(exponent);
            }
            int scale = Math.min(precision, Math.max(0, number.scale()));
            number = number.setScale(scale, RoundingMode.HALF_UP);
            if (exponential && number.compareTo(BigDecimal.TEN) >= 0) {
                number = number.movePointLeft(1).setScale(scale, RoundingMode.HALF_UP);
                exponent++;
            }
            head = sign + number.toPlainString() + (precision > 0 && scale == 0 ? "." : "");
            zeros = precision - scale;
        } else {
            String digits = Double.isInfinite(value) ? "1#INF"
                    : bits == 0xfff8000000000000L ? "1#IND" : "1#QNAN";
            int count = (int) Math.min((long) precision + 1, digits.length());
            char[] rounded = digits.substring(0, count).toCharArray();
            if (count < digits.length() && digits.charAt(count) >= '5') {
                rounded[count - 1]++;
            }
            String text = new String(rounded);
            head = sign + text.charAt(0) + (precision > 0 ? "." + text.substring(1) : "");
            zeros = precision - (count - 1);
        }
        String suffix = "";
        if (exponential) {
            String magnitude = Integer.toString(Math.abs(exponent));
            suffix = "e" + (exponent < 0 ? "-" : "+") + "0".repeat(3 - magnitude.length()) + magnitude;
        }
        long length = (long) head.length() + zeros + suffix.length();
        long padding = Math.max(0, Math.abs((long) width) - length);
        StringBuilder text = new StringBuilder(Math.min(limit, 4096));
        if (width >= 0) {
            appendFloatingPadding(text, ' ', padding, limit);
        }
        text.append(head, 0, Math.min(head.length(), limit - text.length()));
        appendFloatingPadding(text, '0', zeros, limit);
        text.append(suffix, 0, Math.min(suffix.length(), limit - text.length()));
        if (width < 0) {
            appendFloatingPadding(text, ' ', padding, limit);
        }
        return text.toString();
    }

    private static void appendFloatingPadding(StringBuilder text, char character, long count, int limit) {
        int length = (int) Math.min(count, limit - text.length());
        text.append(String.valueOf(character).repeat(length));
    }

    private void outputDevice() {
        dataStackPointer.popInt32(mcodeByteOrder);
        int fileHandle = dataStackPointer.popInt32(mcodeByteOrder);
        int length = dataStackPointer.popInt32(mcodeByteOrder);
        int offset = dataStackPointer.popInt32(mcodeByteOrder);
        byte[] bytes = readMemory(offset, length);
        writeDeviceBytes(fileHandle, bytes);
    }

    private void writeDeviceBytes(int fileHandle, byte[] bytes) {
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