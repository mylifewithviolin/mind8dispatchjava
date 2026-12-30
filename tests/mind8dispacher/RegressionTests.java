package mind8dispacher;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class RegressionTests {
    private static final Pattern C_FUNCTION_LINE =
            Pattern.compile("^\\s*/\\*([0-9A-Fa-f]{4})\\*/\\s*([A-Za-z_][A-Za-z0-9_]*),\\s*$");
    private static final TestCase[] TESTS = {
            new TestCase("function table registration and comparison", RegressionTests::testFunctionTable),
            new TestCase("C function table parser rejects invalid rows", RegressionTests::testCFunctionTableParser),
            new TestCase("Java registrations match the complete C function table",
                    RegressionTests::testFunctionTableAgainstKernelFixture),
            new TestCase("function audit matches current registrations", RegressionTests::testFunctionAudit),
            new TestCase("MCO path resolution and raw-byte isolation", RegressionTests::testMcoPathAndIsolation),
            new TestCase("short MCO is rejected", RegressionTests::testShortMco),
            new TestCase("MCO loader decodes complete files in both byte orders",
                    RegressionTests::testMcoLoadBothByteOrders),
            new TestCase("MCO loader rejects invalid metadata and truncated EDI",
                    RegressionTests::testMcoRejectsInvalidMetadata),
            new TestCase("M-code reads both byte orders and checks bounds", RegressionTests::testMcodePointer),
            new TestCase("LOC reads both byte orders and checks alignment", RegressionTests::testLocTablePointer),
            new TestCase("data and stack pointers enforce bounds and reset", RegressionTests::testMemoryAndStackPointers),
            new TestCase("native stack margin remains bounded and preserves memory", RegressionTests::testStackMargin),
            new TestCase("dispatcher rejects invalid MCO metadata before execution", RegressionTests::testDispatcherRejectsInvalidMco),
            new TestCase("dispatcher handles Mind-word dispatch, branches, restart, and exits",
                    RegressionTests::testDispatcherControlFlow),
            new TestCase("conditional exits preserve return values and consume their immediate",
                    RegressionTests::testConditionalExits),
            new TestCase("counted loops start at one and restore their frame",
                    RegressionTests::testCountedLoop),
            new TestCase("nested loop counters use the proper return stack depth",
                    RegressionTests::testNestedLoopCounters),
            new TestCase("subtraction preserves operand order", RegressionTests::testSubtract),
            new TestCase("integer comparison and division follow signed arithmetic", RegressionTests::testNumeric),
            new TestCase("integer arithmetic and stack operations follow C contracts",
                    RegressionTests::testAdditionalIntegerOperations),
            new TestCase("bitwise, byte order, and pack operations preserve stack shape",
                    RegressionTests::testBitwiseOperations),
            new TestCase("logical operations treat nonzero values as true", RegressionTests::testLogicalAnd),
            new TestCase("word increment wraps without changing adjacent data", RegressionTests::testIncrementWord),
            new TestCase("doubleword increment and decrement wrap", RegressionTests::testDoubleWordAdjustment),
            new TestCase("indirect byte and word variables preserve pointer and neighbors",
                    RegressionTests::testIndirectByteWordVariables),
            new TestCase("direct scalar variables preserve the selected access pointer",
                    RegressionTests::testDirectScalarVariables),
            new TestCase("direct pair and string variables preserve word order and access pointer",
                    RegressionTests::testDirectPairVariables),
            new TestCase("indirect pair variables and local address alias preserve their contracts",
                    RegressionTests::testIndirectPairVariables),
            new TestCase("indirect 64-bit adjustments wrap and preserve adjacent memory",
                    RegressionTests::testIndirectLongAdjustments),
            new TestCase("indirect arithmetic consumes operands and wraps at each width",
                    RegressionTests::testIndirectArithmetic),
            new TestCase("address loads and stores preserve stack metadata and selected pointer",
                    RegressionTests::testAddressLoadsAndStores),
            new TestCase("memory copy and clear handle overlaps, lengths, and aliases",
                    RegressionTests::testMemoryCopyAndClear),
            new TestCase("indirect floating variables use double word order",
                    RegressionTests::testIndirectFloatingVariables),
            new TestCase("four-byte arrays use one-based bounded indices", RegressionTests::testDoubleArray),
            new TestCase("global and local arrays select bounded elements across widths",
                    RegressionTests::testGlobalAndLocalArrays),
            new TestCase("constant arrays select and modify M-code elements",
                    RegressionTests::testConstantArrays),
            new TestCase("short temporary structure accesses preserve address regions",
                    RegressionTests::testShortTemporaryStructure),
            new TestCase("quad and odd string literals retain value and instruction alignment",
                    RegressionTests::testAdditionalLiterals),
            new TestCase("string information composition preserves length", RegressionTests::testStringInfo),
            new TestCase("local memory uses stable byte addresses", RegressionTests::testLocalMemory),
            new TestCase("default structure replaces null only", RegressionTests::testDefaultStructure),
            new TestCase("string instances preserve content and character boundaries",
                    RegressionTests::testStringInstance),
            new TestCase("Windows text mode translates newlines without duplicating CR",
                    RegressionTests::testTextModeNewlineConversion),
            new TestCase("reference output converts split Shift-JIS and CRLF", RegressionTests::testReferenceOutput),
            new TestCase("hello MCO produces the expected output", RegressionTests::testHelloMco),
            new TestCase("dispatcher rejects missing input", RegressionTests::testMissingInput),
            new TestCase("fixture hello", () -> testReferenceFixture("hello")),
            new TestCase("fixture variables", () -> testReferenceFixture("variables")),
            new TestCase("fixture binarysearch", () -> testReferenceFixture("binarysearch")),
            new TestCase("fixture bubblesort", () -> testReferenceFixture("bubblesort")),
            new TestCase("fixture insertsort", () -> testReferenceFixture("insertsort"))
    };

    private RegressionTests() {
    }

    public static void main(String[] args) {
        int failures = 0;
        for (TestCase test : TESTS) {
            try {
                test.action().run();
                System.out.println("PASS " + test.name());
            } catch (Exception | AssertionError failure) {
                failures++;
                System.err.println("FAIL " + test.name() + ": " + failure.getMessage());
            }
        }
        System.out.println((TESTS.length - failures) + "/" + TESTS.length + " tests passed");
        if (failures != 0) {
            System.exit(1);
        }
    }

    private static void testFunctionTable() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        CFunctionTable table = new CFunctionTable();
        table.register(CFunctionTable.FIRST_NUMBER, "BASE", calls::incrementAndGet);
        table.registerAlias(CFunctionTable.FIRST_NUMBER + 1, "ALIAS",
                CFunctionTable.FIRST_NUMBER);
        table.invoke(CFunctionTable.FIRST_NUMBER);
        table.invoke(CFunctionTable.FIRST_NUMBER + 1);
        assertEquals(2, calls.get(), "canonical and alias handlers");
        assertEquals(2, table.registeredCount(), "registered count");

        List<CFunctionTable.Difference> differences = table.compare(List.of(
                new CFunctionTable.CEntry(CFunctionTable.FIRST_NUMBER, "BASE"),
                new CFunctionTable.CEntry(CFunctionTable.FIRST_NUMBER + 1, "ALIAS"),
                new CFunctionTable.CEntry(CFunctionTable.FIRST_NUMBER + 2, "C_ONLY")));
        assertEquals(CFunctionTable.Comparison.MATCH, differences.get(0).comparison(), "base comparison");
        assertEquals(CFunctionTable.Comparison.INTENTIONAL_ALIAS,
                differences.get(1).comparison(), "alias comparison");
        assertEquals(CFunctionTable.Comparison.C_ONLY, differences.get(2).comparison(), "C-only comparison");
        expectThrows(IllegalArgumentException.class,
                () -> table.register(CFunctionTable.FIRST_NUMBER, "DUPLICATE", () -> { }));
        expectThrows(IllegalArgumentException.class,
                () -> table.invoke(CFunctionTable.LAST_NUMBER + 1));
        expectThrows(IllegalArgumentException.class, () -> table.compare(List.of(
                new CFunctionTable.CEntry(CFunctionTable.FIRST_NUMBER, "ONE"),
                new CFunctionTable.CEntry(CFunctionTable.FIRST_NUMBER, "TWO"))));
    }

    private static void testFunctionTableAgainstKernelFixture() throws Exception {
        List<CFunctionTable.CEntry> cEntries = readCFunctionTable();
        assertEquals(743, cEntries.size(), "C function table rows");

        List<CFunctionTable.Difference> differences = new Dispatcher().compareCFunctions(cEntries);
        long matches = differences.stream()
                .filter(difference -> difference.comparison() == CFunctionTable.Comparison.MATCH).count();
        long cOnly = differences.stream()
                .filter(difference -> difference.comparison() == CFunctionTable.Comparison.C_ONLY).count();
        long javaOnly = differences.stream()
                .filter(difference -> difference.comparison() == CFunctionTable.Comparison.JAVA_ONLY).count();
        long nameMismatches = differences.stream()
                .filter(difference -> difference.comparison() == CFunctionTable.Comparison.NAME_MISMATCH).count();
        long aliases = differences.stream()
                .filter(difference -> difference.comparison() == CFunctionTable.Comparison.INTENTIONAL_ALIAS).count();

        assertEquals(743, differences.size(), "compared function numbers");
        if (matches < 85 || matches + cOnly + aliases != 743) {
            throw new AssertionError("C function registrations regressed or classifications are incomplete");
        }
        assertEquals(0L, javaOnly, "Java-only registrations");
        assertEquals(0L, nameMismatches, "registration name mismatches");
        System.out.println("C function table: 743 entries; " + matches + " named registrations; "
                + cOnly + " unregistered; " + aliases + " aliases; 0 name mismatches; 0 Java-only registrations");
    }

    static List<CFunctionTable.CEntry> readCFunctionTable() throws IOException {
        return parseCFunctionTable(Files.readAllLines(Path.of("tests", "fixtures", "c_words.tbl"),
                StandardCharsets.UTF_8));
    }

    private static void testFunctionAudit() throws Exception {
        String audit = FunctionAudit.render();
        assertEquals(Files.readString(FunctionAudit.DEFAULT_OUTPUT, StandardCharsets.UTF_8)
                .replace("\r\n", "\n"), audit,
                "function audit snapshot; regenerate with FunctionAudit");
        assertContains(audit, "| 0x0085 | zzAddBvar | zzAddBvar |", "registered audit entry");
        assertContains(audit, "| 0x0061 | zzPopMemory | zzPopMemory | ALIAS |",
                "alias audit entry");
        assertContains(audit, "| 0x02F6 | other_dummy_08 | - | UNREGISTERED |",
                "unregistered audit entry");
    }

    private static void testCFunctionTableParser() throws Exception {
        List<CFunctionTable.CEntry> entries = parseCFunctionTable(List.of(
                "/*0010*/ zzEndExecute,", " /*0011*/ jikkou, "));
        assertEquals(2, entries.size(), "valid C table rows");
        assertEquals("jikkou", entries.get(1).name(), "parsed function name");
        expectThrows(IOException.class, () -> parseCFunctionTable(List.of("/*0010*/ ,")));
        expectThrows(IOException.class, () -> parseCFunctionTable(List.of("/*0010*/ bad name,")));
        expectThrows(IOException.class, () -> parseCFunctionTable(List.of("not a table row")));
        expectThrows(IOException.class, () -> parseCFunctionTable(List.of(
                "/*0010*/ first,", "/*0010*/ second,")));
        expectThrows(IOException.class, () -> parseCFunctionTable(List.of("/*000F*/ reserved,")));
    }

    private static List<CFunctionTable.CEntry> parseCFunctionTable(List<String> lines) throws IOException {
        List<CFunctionTable.CEntry> entries = new ArrayList<>();
        Set<Integer> numbers = new HashSet<>();
        for (int lineNumber = 1; lineNumber <= lines.size(); lineNumber++) {
            Matcher matcher = C_FUNCTION_LINE.matcher(lines.get(lineNumber - 1));
            if (!matcher.matches()) {
                throw new IOException("Invalid C function table row at line " + lineNumber);
            }
            int number = Integer.parseInt(matcher.group(1), 16);
            if (number < CFunctionTable.FIRST_NUMBER || number > CFunctionTable.LAST_NUMBER) {
                throw new IOException(String.format("C function number 0x%04X is out of range at line %d",
                        number, lineNumber));
            }
            if (!numbers.add(number)) {
                throw new IOException(String.format("Duplicate C function number 0x%04X at line %d",
                        number, lineNumber));
            }
            entries.add(new CFunctionTable.CEntry(number, matcher.group(2)));
        }
        return List.copyOf(entries);
    }

    private static void testMcoPathAndIsolation() throws Exception {
        byte[] fixtureBytes = new byte[McoLoader.FOOTER_SIZE];
        fixtureBytes[0] = 0x4d;
        fixtureBytes[1] = 0x43;
        try (TempMco fixture = new TempMco(fixtureBytes)) {
            Path extensionless = fixture.path().resolveSibling("fixture");
            Path resolved = McoLoader.resolvePath(new String[] { extensionless.toString() });
            assertEquals(fixture.path().toAbsolutePath().normalize(), resolved, "resolved MCO path");
            try (TempMco uppercaseFixture = new TempMco(fixtureBytes, "fixture.MCO")) {
                assertEquals(uppercaseFixture.path().toAbsolutePath().normalize(),
                        McoLoader.resolvePath(new String[] { uppercaseFixture.path().toString() }),
                        "uppercase MCO extension");
            }

            McoLoader.RawMco raw = McoLoader.readRaw(resolved);
            assertEquals(fixtureBytes.length, raw.size(), "raw MCO size");
            byte[] returnedBytes = raw.bytes();
            returnedBytes[0] = 0;
            assertEquals((byte) 0x4d, raw.bytes()[0], "defensive copy");
        }
    }

    private static void testShortMco() throws Exception {
        try (TempMco fixture = new TempMco(new byte[McoLoader.FOOTER_SIZE - 1])) {
            expectThrows(IOException.class, () -> McoLoader.readRaw(fixture.path()));
        }
    }

    private static void testMcoLoadBothByteOrders() throws Exception {
        byte[] expectedMcode = new byte[0x78];
        writeUnsignedShort(expectedMcode, 0x70, 0x0017, ByteOrder.nativeOrder());
        writeUnsignedInt(expectedMcode, 0x72, 0x12345678L, ByteOrder.nativeOrder());
        byte[] expectedLocTable = new byte[Integer.BYTES];
        writeUnsignedInt(expectedLocTable, 0, 0x70, ByteOrder.nativeOrder());

        for (ByteOrder fileOrder : List.of(ByteOrder.LITTLE_ENDIAN, ByteOrder.BIG_ENDIAN)) {
            byte[] fixtureBytes = createEndianMco(fileOrder, expectedMcode, expectedLocTable);
            try (TempMco fixture = new TempMco(fixtureBytes)) {
                McoLoader.LoadedMco loaded = McoLoader.load(fixture.path());
                assertEquals(fileOrder, loaded.fileByteOrder(), fileOrder + " footer byte order");
                assertEquals(fileOrder != ByteOrder.nativeOrder(), loaded.byteSwapped(),
                        fileOrder + " endian conversion flag");
                assertArrayEquals(expectedMcode, loaded.mcode(), fileOrder + " M-code conversion");
                assertArrayEquals(expectedLocTable, loaded.locTable(), fileOrder + " LOC conversion");
                assertEquals(0x12345678L, new MCodePointer(loaded.mcode(), 0x72)
                        .readUnsignedInt(ByteOrder.nativeOrder()), fileOrder + " 32-bit EDI conversion");
            }
        }
    }

    private static byte[] createEndianMco(ByteOrder fileOrder, byte[] expectedMcode, byte[] expectedLocTable) {
        boolean needsEdi = fileOrder != ByteOrder.nativeOrder();
        byte[] fileMcode = expectedMcode.clone();
        byte[] fileLocTable = expectedLocTable.clone();
        byte[] endianInfo = needsEdi ? new byte[expectedMcode.length / 8] : new byte[0];
        if (needsEdi) {
            for (int wordOffset = 0; wordOffset < expectedMcode.length; wordOffset += Short.BYTES) {
                int code = wordOffset == 0x72 ? 2 : wordOffset == 0x74 ? 0 : 1;
                if (wordOffset != 0x74) {
                    reverse(fileMcode, wordOffset, code == 2 ? Integer.BYTES : Short.BYTES);
                }
                int wordIndex = wordOffset / Short.BYTES;
                endianInfo[wordIndex / 4] |= (byte) (code << (6 - 2 * (wordIndex % 4)));
            }
            reverse(fileLocTable, 0, Integer.BYTES);
        }

        int payloadLength = fileMcode.length + fileLocTable.length + endianInfo.length;
        byte[] result = new byte[payloadLength + McoLoader.FOOTER_SIZE];
        System.arraycopy(fileMcode, 0, result, 0, fileMcode.length);
        System.arraycopy(fileLocTable, 0, result, fileMcode.length, fileLocTable.length);
        System.arraycopy(endianInfo, 0, result, fileMcode.length + fileLocTable.length, endianInfo.length);
        writeFooter(result, fileOrder, fileMcode.length, fileLocTable.length);
        return result;
    }

    private static void testMcoRejectsInvalidMetadata() throws Exception {
        byte[] valid = createMco(ByteOrder.nativeOrder(), 0x0017);
        int footer = valid.length - McoLoader.FOOTER_SIZE;
        List<McoMutation> invalidCases = List.of(
                new McoMutation("mark", bytes -> bytes[footer] = 'X'),
                new McoMutation("version", bytes -> bytes[footer + 3] = 0x70),
                new McoMutation("MAIN", bytes -> writeUnsignedShort(bytes, footer + 4, 0,
                        ByteOrder.nativeOrder())),
                new McoMutation("runtime", bytes -> bytes[footer + 20] = 9),
                new McoMutation("serial", bytes -> writeUnsignedShort(bytes, footer + 22,
                        McoLoader.SERIAL_NUMBER + 1, ByteOrder.nativeOrder())),
                new McoMutation("M-code size", bytes -> writeUnsignedInt(bytes, footer + 8, 0x71,
                        ByteOrder.nativeOrder())),
                new McoMutation("LOC size", bytes -> writeUnsignedInt(bytes, footer + 12, 0,
                        ByteOrder.nativeOrder())),
                new McoMutation("data size", bytes -> writeUnsignedInt(bytes, footer + 16, 0x80000000L,
                        ByteOrder.nativeOrder())),
                new McoMutation("data stack size", bytes -> writeUnsignedInt(bytes, footer + 24, 0,
                        ByteOrder.nativeOrder())),
                new McoMutation("return stack size", bytes -> writeUnsignedInt(bytes, footer + 28, 0,
                        ByteOrder.nativeOrder())),
                new McoMutation("payload boundary", bytes -> writeUnsignedInt(bytes, footer + 8, 0x80,
                        ByteOrder.nativeOrder())));

        for (McoMutation invalidCase : invalidCases) {
            byte[] mutated = valid.clone();
            invalidCase.mutation().accept(mutated);
            try (TempMco fixture = new TempMco(mutated)) {
                expectThrows(IOException.class, () -> McoLoader.load(fixture.path()));
            }
        }

        ByteOrder oppositeOrder = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN
                ? ByteOrder.BIG_ENDIAN
                : ByteOrder.LITTLE_ENDIAN;
        byte[] missingEdi = createMco(oppositeOrder, false, 0x0017);
        try (TempMco fixture = new TempMco(missingEdi)) {
            expectThrows(IOException.class, () -> McoLoader.load(fixture.path()));
        }
    }

    private static void testDispatcherControlFlow() throws Exception {
        CapturedRun mindWord = runSyntheticMco(0x72, 0x8000, 0x0017);
        assertEquals(0, mindWord.exitCode(), "Mind-word dispatch exit code");
        assertEquals("", mindWord.stdout(), "Mind-word dispatch stdout");

        CapturedRun restarted = runSyntheticMco(0x70, 0x0016, 0x0015, 0x0017);
        assertEquals(0, restarted.exitCode(), "stack-reset resume exit code");
        assertEquals("", restarted.stderr(), "stack-reset resume stderr");

        CapturedRun trueBranch = runSyntheticMco(0x70,
                0x00a0, 1, 0x00ec, 8,
                0x00a0, 0, 0x0014,
                0x00a0, 5, 0x0014);
        assertEquals(0, trueBranch.exitCode(), "true branch process exit code");
        CapturedRun falseBranch = runSyntheticMco(0x70,
                0x00a0, 0, 0x00ec, 8,
                0x00a0, 0, 0x0014,
                0x00a0, 5, 0x0014);
        assertEquals(5, falseBranch.exitCode(), "false branch process exit code");
        for (int opcode : new int[] { 0x00ec, 0x00ed }) {
            CapturedRun negativeBranch = runSyntheticMco(0x70,
                    0x00a1, 0xffff, opcode, 8,
                    0x00a0, 0, 0x0014,
                    0x00a0, 5, 0x0014);
            assertEquals(opcode == 0x00ec ? 0 : 5, negativeBranch.exitCode(),
                    "negative condition is nonzero");
            assertEquals("", negativeBranch.stderr(), "negative branch stderr");
        }

        CapturedRun emergencyExit = runSyntheticMco(0x70, 0x0013);
        assertEquals(1, emergencyExit.exitCode(), "emergency exit code");
        CapturedRun localFrame = runSyntheticMco(0x78,
                0x8000, 0x00a0, 7, 0x0014, 0x0019, 0x0021);
        assertEquals(7, localFrame.exitCode(), "return after releasing a local frame");
        assertEquals("", localFrame.stderr(), "local frame stderr");
        CapturedRun genericFrame = runSyntheticMco(0x78,
                0x8000, 0x00a0, 7, 0x0014, 0x0019, 0x0027, 2);
        assertEquals(7, genericFrame.exitCode(), "generic frame return");
        assertEquals("", genericFrame.stderr(), "generic frame stderr");
        for (int condition : new int[] { 0, 1 }) {
            CapturedRun conditionalExit = runSyntheticMco(0x78,
                    0x8000, 0x00a0, 9, 0x0014, 0x0019, 0x00a0, condition,
                    0x002b, 2, 0x00a0, 1, 0x0014);
            assertEquals(condition == 0 ? 9 : 1, conditionalExit.exitCode(), "conditional frame exit");
            assertEquals("", conditionalExit.stderr(), "conditional frame exit stderr");
        }
        CapturedRun relativeJump = runSyntheticMco(0x70,
                0x002e, 8, 0x00a0, 1, 0x0014, 0x00a0, 7, 0x0014);
        assertEquals(7, relativeJump.exitCode(), "relative jump target");
        assertEquals("", relativeJump.stderr(), "relative jump stderr");
    }

    private static void testConditionalExits() throws Exception {
        for (int opcode = 0x0028; opcode <= 0x002d; opcode++) {
            boolean pushesResult = opcode != 0x0028 && opcode != 0x002b;
            boolean exitOnNonzero = opcode <= 0x002a;
            for (int condition : new int[] { 0, 1, -1 }) {
                int literal = condition < 0 ? 0x00a1 : 0x00a0;
                int literalValue = condition < 0 ? 0xffff : condition;
                CapturedRun result;
                if (pushesResult) {
                    result = runSyntheticMco(0x7c,
                            0x00a0, 10, 0x8000, 0x0107, 0x0014, 0x0017,
                            0x0019, literal, literalValue, opcode, 2, 0x00a0, 7, 0x0014);
                } else {
                    result = runSyntheticMco(0x7a,
                            0x00a0, 10, 0x8000, 0x0014, 0x0017,
                            0x0019, literal, literalValue, opcode, 2, 0x00a0, 7, 0x0014);
                }
                boolean exits = (condition != 0) == exitOnNonzero;
                int returnValue = opcode == 0x002a || opcode == 0x002d ? 1 : 0;
                assertEquals(exits ? 10 + returnValue : 7, result.exitCode(),
                        String.format("conditional exit 0x%04X with %d", opcode, condition));
                assertEquals("", result.stderr(), "conditional exit stderr");
            }
        }
    }

    private static void testTextModeNewlineConversion() {
        byte[] input = { 'a', '\n', 'b', '\r', '\n' };
        byte[] expected = { 'a', '\r', '\n', 'b', '\r', '\n' };
        assertArrayEquals(expected, Dispatcher.translateTextNewlines(input), "text-mode newline conversion");
        assertArrayEquals(new byte[] { 'a', '\n', 'b', '\r', '\n' }, input,
                "caller-owned input remains unchanged");
    }

    private static void testReferenceOutput() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (PrintStream output = new PrintStream(bytes, true, StandardCharsets.UTF_8)) {
            Dispatcher.ReferenceOutput reference = new Dispatcher.ReferenceOutput(output);
            reference.write(new byte[] { (byte) 0x82 }, false);
            reference.write(new byte[] { (byte) 0xa0, '\r' }, false);
            reference.write(new byte[] { '\n', 'x', '\r' }, false);
            reference.write(new byte[0], true);
        }
        assertArrayEquals("あ\nx\r".getBytes(StandardCharsets.UTF_8), bytes.toByteArray(),
                "reference output encoding and newlines");
        try (PrintStream output = new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8)) {
            Dispatcher.ReferenceOutput reference = new Dispatcher.ReferenceOutput(output);
            reference.write(new byte[] { (byte) 0x82 }, false);
            expectThrows(IOException.class, () -> reference.write(new byte[0], true));
        }
        Path fixture = Path.of("tests", "fixtures", "hello.mco");
        CapturedRun result = runDispatcher("--reference-output", fixture.toString());
        assertEquals(0, result.exitCode(), "reference hello exit");
        assertEquals("Hello by mind8", result.stdout(), "reference hello output");
        assertEquals("", result.stderr(), "reference hello stderr");
    }

    private static void testCountedLoop() throws Exception {
        for (int count : new int[] { 0, 1, 3 }) {
            CapturedRun result = runSyntheticMco(0x70,
                    0x00a0, 0, 0x00a0, count, 0x00ee, 10,
                    0x00f1, 0x0107, 0x00ef, 0xfffa, 0x0014);
            assertEquals(count * (count + 1) / 2, result.exitCode(), "loop sum for " + count);
            assertEquals("", result.stderr(), "loop stderr for " + count);
        }

        CapturedRun broken = runSyntheticMco(0x70,
                0x00a0, 3, 0x00ee, 10, 0x00f0, 6, 0x00ef, 0xfffc,
                0x00a0, 7, 0x0014);
        assertEquals(7, broken.exitCode(), "break exits counted loop");
        assertEquals("", broken.stderr(), "break loop stderr");
    }

    private static void testNestedLoopCounters() throws Exception {
        for (int[] test : new int[][] {
                { 0x00f1, 1 }, { 0x00f2, 0 }, { 0x00f3, 2 }, { 0x00f4, 3 },
                { 0x00f5, 1 }, { 0x00f6, 0 }, { 0x00f7, 2 }, { 0x00f8, 2 }
        }) {
            CapturedRun result = runSyntheticMco(0x70,
                    0x00a0, 2, 0x00ee, 2, 0x00a0, 3, 0x00ee, 2, test[0], 0x0014);
            assertEquals(test[1], result.exitCode(), String.format("loop counter 0x%04X", test[0]));
            assertEquals("", result.stderr(), "nested loop counter stderr");
        }
        CapturedRun missing = runSyntheticMco(0x70, 0x00f8, 0x0017);
        assertEquals(1, missing.exitCode(), "missing loop frame exit");
        assertContains(missing.stderr(), "Stack read underflow", "missing loop frame diagnostic");
    }

    private static void testSubtract() throws Exception {
        CapturedRun result = runSyntheticMco(0x70,
                0x00a0, 3, 0x00a0, 7, 0x010a, 0x0014);
        assertEquals(-4, result.exitCode(), "signed subtraction");
        assertEquals("", result.stderr(), "subtraction stderr");
    }

    private static void testNumeric() throws Exception {
        CapturedRun equals = runSyntheticMco(0x70, 0x00a0, 7, 0x00a0, 7, 0x0114, 0x0014);
        assertEquals(1, equals.exitCode(), "equal integers");
        assertEquals("", equals.stderr(), "comparison stderr");
        CapturedRun division = runSyntheticMco(0x70,
                0x00a1, 0xfff9, 0x00a0, 3, 0x010d, 0x0107, 0x0014);
        assertEquals(-3, division.exitCode(), "negative remainder and quotient");
        assertEquals("", division.stderr(), "division stderr");
        CapturedRun zero = runSyntheticMco(0x70, 0x00a0, 7, 0x0095, 0x010d, 0x0017);
        assertEquals(1, zero.exitCode(), "division by zero exit");
        assertContains(zero.stderr(), "/ by zero", "division by zero diagnostic");
        CapturedRun quotient = runSyntheticMco(0x70, 0x00a1, 0xfff9, 0x00a0, 3, 0x010c, 0x0014);
        assertEquals(-2, quotient.exitCode(), "signed quotient truncates toward zero");
        assertEquals("", quotient.stderr(), "quotient stderr");
        CapturedRun quotientZero = runSyntheticMco(0x70, 0x00a0, 7, 0x0095, 0x010c, 0x0017);
        assertEquals(1, quotientZero.exitCode(), "quotient division by zero exit");
        assertContains(quotientZero.stderr(), "/ by zero", "quotient division by zero diagnostic");
    }

    private static void testAdditionalIntegerOperations() throws Exception {
        assertNumeric(0, 0x0095, 0x00ff, 0x0014);
        assertNumeric(1, 0x00a1, 0xffff, 0x00ff, 0x0014);
        assertNumeric(-21, 0x00a1, 0xfff9, 0x00a0, 3, 0x010b, 0x0014);
        assertNumeric(-1, 0x00a1, 0xfff9, 0x00a0, 3, 0x010f, 0x0014);
        assertNumeric(-12, 0x00a1, 0xfff9, 0x00a0, 3, 0x010e,
                0x00a0, 10, 0x010b, 0x0107, 0x0014);
        assertNumeric(-7, 0x00a1, 0xfff9, 0x00a0, 3, 0x0116, 0x0014);
        assertNumeric(3, 0x00a1, 0xfff9, 0x00a0, 3, 0x0117, 0x0014);
        assertNumeric(1, 0x00a0, 3, 0x00a0, 3, 0x00a0, 7, 0x0118, 0x0014);
        assertNumeric(0, 0x00a0, 2, 0x00a0, 3, 0x00a0, 7, 0x0118, 0x0014);
        assertNumeric(1, 0x00a0, 7, 0x00a0, 3, 0x00a0, 7, 0x0119, 0x0014);
        assertNumeric(0, 0x00a0, 2, 0x00a0, 3, 0x00a0, 7, 0x0119, 0x0014);
        assertNumeric(7, 0x00a1, 0xfff9, 0x011b, 0x0014);
        assertNumeric(10, 0x00a0, 2, 0x00a0, 3, 0x011d,
                0x0107, 0x0107, 0x0107, 0x0014);
        assertNumeric(1, 0x0095, 0x011f, 0x0014);
        assertNumeric(0, 0x00a1, 0xffff, 0x011f, 0x0014);
        assertNumeric(0, 0x0095, 0x0120, 0x0014);
        assertNumeric(1, 0x0096, 0x0120, 0x0014);
        assertNumeric(5, 0x00a0, 3, 0x00a0, 5, 0x0123, 0x0014);
        assertNumeric(7, 0x00a0, 7, 0x00a0, 2, 0x00a0, 3, 0x0124, 0x0014);
        for (int opcode : new int[] { 0x00ff, 0x011f, 0x0120 }) {
            assertNumeric(9, 0x00a0, 7, 0x00a0, 9, 0x00bf, opcode, 0x00be, 0x0014);
        }
        assertNumeric(9, 0x00a0, 3, 0x00a0, 5, 0x00a0, 9, 0x00bf,
                0x0123, 0x00be, 0x0014);
        for (int opcode : new int[] { 0x010e, 0x010f }) {
            CapturedRun result = runNumericMco(0x00a0, 7, 0x0095, opcode, 0x0017);
            assertEquals(1, result.exitCode(), "division by zero exit");
            assertContains(result.stderr(), "/ by zero", "division by zero diagnostic");
        }
    }

    private static void assertNumeric(int expected, int... instructions) throws Exception {
        CapturedRun result = runNumericMco(instructions);
        assertEquals(expected, result.exitCode(), "integer operation result");
        assertEquals("", result.stderr(), "integer operation stderr");
    }

    private static CapturedRun runNumericMco(int... instructions) throws Exception {
        byte[] mco = createMco(ByteOrder.nativeOrder(), instructions);
        writeUnsignedInt(mco, mco.length - McoLoader.FOOTER_SIZE + 24, 64, ByteOrder.nativeOrder());
        try (TempMco fixture = new TempMco(mco)) {
            return runDispatcher(fixture.path().toString());
        }
    }

    private static void testBitwiseOperations() throws Exception {
        int first = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN ? 0xabcd : 0x1234;
        int second = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN ? 0x1234 : 0xabcd;
        for (int[] test : new int[][] {
                { 0x0125, 0x1234abdc }, { 0x0126, 0x1234cdab }, { 0x0127, 0x1234cdab },
                { 0x0128, 0xabcd1234 }, { 0x0129, 0xcdab3412 },
                { 0x012c, 0x0c }, { 0x012d, 0x0d }, { 0x012e, 0xab },
                { 0x012f, 0xcd }, { 0x0130, 0x1234 }, { 0x0131, 0xabcd },
                { 0x0137, ~0x1234abcd }
        }) {
            assertNumeric(test[1], 0x00a2, first, second, test[0], 0x0014);
        }
        assertNumeric(ByteOrder.nativeOrder() == ByteOrder.BIG_ENDIAN ? 1 : 0, 0x012a, 0x0014);
        assertNumeric(ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN ? 1 : 0, 0x012b, 0x0014);
        assertNumeric(0x0303, 0x00a0, 0x0f0f, 0x00a0, 0x3333, 0x0134, 0x0014);
        assertNumeric(0x3f3f, 0x00a0, 0x0f0f, 0x00a0, 0x3333, 0x0135, 0x0014);
        assertNumeric(0x3c3c, 0x00a0, 0x0f0f, 0x00a0, 0x3333, 0x0136, 0x0014);
        assertNumeric(0x003400cd, 0x00a2, first, second, 0x0139, 0x00ff, 0x00ff, 0x0014);
        assertNumeric(0x1234abdd, 0x00a2, first, second, 0x013a, 0x0010, 0x0014);
        int orFirst = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN ? 0x0010 : 0x0001;
        int orSecond = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN ? 0x0001 : 0x0010;
        assertNumeric(0x1235abdd, 0x00a2, first, second, 0x013b, orFirst, orSecond, 0x0014);
        assertNumeric(0x1234abcd, 0x00a0, 0x1234, 0x00a0, 0xabcd, 0x013c, 0x0014);
        assertNumeric(0xbe01, 0x00a2, first, second, 0x013d, 0x0107, 0x0014);
        assertNumeric(9, 0x00a0, 0x1234, 0x00a0, 9, 0x00bf,
                0x00a0, 0x00ff, 0x0134, 0x00be, 0x0014);
    }

    private static void testReferenceFixture(String name) throws Exception {
        Path directory = Files.createTempDirectory("mind8-fixture-");
        Path stdout = directory.resolve("stdout");
        Path stderr = directory.resolve("stderr");
        try {
            Path java = Path.of(System.getProperty("java.home"), "bin",
                    System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java");
            Process process = new ProcessBuilder(java.toString(), "-cp", System.getProperty("java.class.path"),
                    "mind8dispacher.Main", "--reference-output",
                    Path.of("tests", "fixtures", name + ".mco").toString())
                    .redirectOutput(stdout.toFile()).redirectError(stderr.toFile()).start();
            if (!process.waitFor(30, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                process.waitFor();
                throw new AssertionError(name + " timed out after 30 seconds");
            }
            byte[] actual = Files.readAllBytes(stdout);
            byte[] expected = Files.readAllBytes(Path.of("tests", "fixtures", "reference", name + ".stdout.txt"));
            byte[] errors = Files.readAllBytes(stderr);
            if (process.exitValue() != 0 || errors.length != 0 || !Arrays.equals(expected, actual)) {
                int mismatch = Arrays.mismatch(expected, actual);
                throw new AssertionError(name + ": exit=" + process.exitValue() + ", stdout length="
                        + actual.length + ", expected length=" + expected.length + ", first mismatch=" + mismatch
                        + ", stderr=" + new String(errors, StandardCharsets.UTF_8));
            }
        } finally {
            Files.deleteIfExists(stdout);
            Files.deleteIfExists(stderr);
            Files.delete(directory);
        }
    }

    private static void testLogicalAnd() throws Exception {
        for (int[] values : new int[][] { {0, 0, 0}, {0, 3, 0}, {2, 0, 0}, {2, 3, 1} }) {
            CapturedRun result = runSyntheticMco(0x70,
                    0x00a0, values[0], 0x00a0, values[1], 0x00fd, 0x0014);
            assertEquals(values[2], result.exitCode(), "logical conjunction");
            assertEquals("", result.stderr(), "logical conjunction stderr");
        }
        for (int value : new int[] { 0, 3 }) {
            CapturedRun result = runSyntheticMco(0x70, 0x00a0, value, 0x0100, 0x0014);
            assertEquals(value == 0 ? 1 : 0, result.exitCode(), "logical negation");
            assertEquals("", result.stderr(), "logical negation stderr");
        }
    }

    private static void testIncrementWord() throws Exception {
        for (int initial : new int[] { 41, 0xffff }) {
            CapturedRun result = runSyntheticMco(0x70,
                    0x0019, 0x00a0, initial, 0x006a, 0, 0x003a, 0x0078,
                    0x0054, 0, 0x0014);
            assertEquals((initial + 1) & 0xffff, result.exitCode(), "incremented word");
            assertEquals("", result.stderr(), "increment word stderr");
        }
        CapturedRun neighbor = runSyntheticMco(0x70,
                0x0019, 0x00a0, 9, 0x006a, 2, 0x003a, 0x0078, 0x0054, 2, 0x0014);
        assertEquals(9, neighbor.exitCode(), "adjacent word");
        assertEquals("", neighbor.stderr(), "adjacent word stderr");
    }

    private static void testDoubleWordAdjustment() throws Exception {
        for (int initial : new int[] { 0, 5 }) {
            CapturedRun result = runSyntheticMco(0x70,
                    0x0019, 0x00a0, initial, 0x006b, 0, 0x003a, 0x007d, 0x0055, 0,
                    initial == 0 ? 0x00a1 : 0x00a0, initial == 0 ? 0xffff : 4, 0x0114, 0x0014);
            assertEquals(1, result.exitCode(), "decremented doubleword");
            assertEquals("", result.stderr(), "decrement doubleword stderr");
        }
        for (int initial : new int[] { 0, 0xffff }) {
            CapturedRun result = runSyntheticMco(0x70,
                    0x0019, initial == 0 ? 0x00a0 : 0x00a1, initial,
                    0x006b, 0, 0x003a, 0x0079, 0x0055, 0, 0x0014);
            assertEquals(initial == 0 ? 1 : 0, result.exitCode(), "incremented doubleword");
            assertEquals("", result.stderr(), "increment doubleword stderr");
        }
    }

    private static void testIndirectByteWordVariables() throws Exception {
        for (int[] test : new int[][] {
                { 0x006f, 0x00ff, 0, 0x0045 },
                { 0x0077, 0x00ff, 0, 0x0045 },
                { 0x0077, 41, 42, 0x0045 },
                { 0x007b, 0, 0xff, 0x0045 },
                { 0x007c, 0, 0xffff, 0x0046 },
                { 0x007f, 0xff, 1, 0x0045 }
        }) {
            CapturedRun result = runSyntheticMco(0x70,
                    0x0019, 0x00a0, test[1], 0x006a, 0, 0x003a, test[0],
                    test[3], test[3], 0x0107, 0x0014);
            assertEquals(test[2] * 2, result.exitCode(), String.format("indirect 0x%04X", test[0]));
            assertEquals("", result.stderr(), "indirect variable stderr");
        }
        for (int[] test : new int[][] {
                { 0x005a, 0x1234, 0x34, 0x0045 },
                { 0x005b, 0xabcd, 0xabcd, 0x0046 }
        }) {
            CapturedRun result = runSyntheticMco(0x70,
                    0x0019, 0x003a, 0x00a0, test[1], test[0],
                    test[3], test[3], 0x0107, 0x0014);
            assertEquals(test[2] * 2, result.exitCode(), String.format("indirect 0x%04X", test[0]));
            assertEquals("", result.stderr(), "indirect write stderr");
        }
        for (int opcode : new int[] { 0x006f, 0x0077, 0x007b, 0x007c, 0x007f }) {
            CapturedRun neighbor = runSyntheticMco(0x70,
                    0x0019, 0x00a0, 0x5a5a, 0x006a, 2, 0x003a, opcode,
                    0x0054, 2, 0x0014);
            assertEquals(0x5a5a, neighbor.exitCode(), String.format("neighbor after 0x%04X", opcode));
            assertEquals("", neighbor.stderr(), "indirect neighbor stderr");
        }
    }

    private static void testDirectScalarVariables() throws Exception {
        for (int[] test : new int[][] {
                { 0x0063, 0x004c, 0x34 },
                { 0x0064, 0x004d, 0x1234 },
                { 0x0065, 0x004e, 0x1234 }
        }) {
            CapturedRun writePointer = runSyntheticMco(0x70,
                    0x0019, 0x00a0, 9, 0x0069, 0, 0x003a,
                    0x00a0, 0x1234, test[0], 0, 0, 0x0045, 0x0014);
            assertEquals(9, writePointer.exitCode(), "direct write preserves selected local address");
            assertEquals("", writePointer.stderr(), "direct write stderr");

            CapturedRun readPointer = runSyntheticMco(0x70,
                    0x0019, 0x00a0, 0x1234, test[0], 0, 0,
                    0x00a0, 9, 0x0069, 0, 0x003a,
                    test[1], 0, 0, 0x0045, 0x0107, 0x0014);
            assertEquals(test[2] + 9, readPointer.exitCode(), "direct read value and selected address");
            assertEquals("", readPointer.stderr(), "direct read stderr");
        }
        CapturedRun outOfBounds = runSyntheticMco(0x70, 0x004d, 15, 0, 0x0017);
        assertEquals(1, outOfBounds.exitCode(), "out-of-bounds direct read exit");
        assertContains(outOfBounds.stderr(), "exceeds the available region", "direct read bounds diagnostic");
    }

    private static void testDirectPairVariables() throws Exception {
        for (int[] test : new int[][] {
                { 0x0066, 0x004f, 9 }, { 0x0066, 0x0050, 5 },
                { 0x0067, 0x004f, 5 }, { 0x0067, 0x0050, 9 },
                { 0x0068, 0x0051, 9 }
        }) {
            CapturedRun order = runSyntheticMco(0x70,
                    0x00a0, 5, 0x00a0, 9, 0x00bf, test[0], 0, 0,
                    test[1], 0, 0, 0x00be, 0x0014);
            assertEquals(test[2], order.exitCode(), "direct pair word order");
            assertEquals("", order.stderr(), "direct pair stderr");

            CapturedRun writePointer = runSyntheticMco(0x70,
                    0x0019, 0x00a0, 9, 0x0069, 0, 0x003a,
                    0x00a0, 5, 0x00a0, 9, 0x00bf, test[0], 0, 0, 0x0045, 0x0014);
            assertEquals(9, writePointer.exitCode(), "direct pair write preserves selected address");
            assertEquals("", writePointer.stderr(), "direct pair write stderr");

            CapturedRun readPointer = runSyntheticMco(0x70,
                    0x0019, 0x00a0, 5, 0x00a0, 9, 0x00bf, test[0], 0, 0,
                    0x00a0, 9, 0x0069, 0, 0x003a,
                    test[1], 0, 0, 0x0122, 0x0045, 0x0014);
            assertEquals(9, readPointer.exitCode(), "direct pair read preserves selected address");
            assertEquals("", readPointer.stderr(), "direct pair read stderr");
        }
        CapturedRun string = runSyntheticMco(0x70,
                0x0019, 0x00a0, 3, 0x0065, 0, 0, 0x00a0, 1, 0x0065, 4, 0,
                0x00a0, 9, 0x0069, 0, 0x003a, 0x0052, 0, 0, 0x0122, 0x0045, 0x0014);
        assertEquals(9, string.exitCode(), "direct string read preserves selected address");
        assertEquals("", string.stderr(), "direct string read stderr");

        CapturedRun content = runSyntheticMco(0x70,
                0x00a0, 3, 0x0065, 0, 0, 0x00a0, 1, 0x0065, 4, 0,
                0x00a0, 77, 0x0063, 9, 0, 0x0052, 0, 0,
                0x008f, 0x00be, 0x0122, 0x0014);
        assertEquals(77, content.exitCode(), "direct string address includes header and margin");
        assertEquals("", content.stderr(), "direct string content stderr");

        CapturedRun bounds = runSyntheticMco(0x70, 0x004f, 12, 0, 0x0017);
        assertEquals(1, bounds.exitCode(), "direct pair read rejects truncated variable");
        assertContains(bounds.stderr(), "exceeds the available region", "direct pair bounds diagnostic");
    }

    private static void testIndirectPairVariables() throws Exception {
        for (int[] test : new int[][] {
                { 0x005d, 0x0048, 9, 5 }, { 0x005d, 0x0049, 5, 5 },
                { 0x005e, 0x0048, 5, 9 }, { 0x005e, 0x0049, 9, 9 },
                { 0x005f, 0x004a, 9, 9 }
        }) {
            for (boolean local : new boolean[] { false, true }) {
                int[] point = local ? new int[] { 0x001c, 0x003a } : new int[] { 0x0036, 0, 0 };
                int[] prefix = Arrays.copyOf(point, point.length + 5);
                System.arraycopy(new int[] { 0x00a0, 5, 0x00a0, 9, 0x00bf }, 0, prefix, point.length, 5);
                int[] order = Arrays.copyOf(prefix, prefix.length + 4);
                System.arraycopy(new int[] { test[0], test[1], 0x00be, 0x0014 }, 0, order, prefix.length, 4);
                CapturedRun result = runSyntheticMco(0x70, order);
                assertEquals(test[2], result.exitCode(), "indirect pair word order");
                assertEquals("", result.stderr(), "indirect pair stderr");

                int[] pointer = Arrays.copyOf(prefix, prefix.length + 5);
                System.arraycopy(new int[] { test[0], test[1], 0x0122, 0x0047, 0x0014 },
                        0, pointer, prefix.length, 5);
                CapturedRun preserved = runSyntheticMco(0x70, pointer);
                assertEquals(test[3], preserved.exitCode(), "indirect pair preserves selected address");
                assertEquals("", preserved.stderr(), "indirect pair address stderr");
            }
        }
        for (int opcode : new int[] { 0x0043, 0x0044 }) {
            CapturedRun alias = runSyntheticMco(0x70,
                    0x0019, 0x00a0, 77, 0x0069, 0, opcode, 0, 1, 0x008f, 0x00be, 0x0122, 0x0014);
            assertEquals(77, alias.exitCode(), "local address alias reads selected byte");
            assertEquals("", alias.stderr(), "local address alias stderr");
        }
        for (int[] setup : new int[][] {
                { 0x00a0, 3, 0x0065, 0, 0, 0x00a0, 1, 0x0065, 4, 0,
                        0x00a0, 66, 0x0063, 8, 0, 0x00a0, 77, 0x0063, 9, 0, 0x0036, 0, 0 },
                { 0x001c, 0x00a0, 3, 0x006b, 0, 0x00a0, 1, 0x006b, 4,
                        0x00a0, 66, 0x0069, 8, 0x00a0, 77, 0x0069, 9, 0x003a }
        }) {
            int[][] suffixes = {
                    { 0x004b, 0x00be, 0x0014 },
                    { 0x004b, 0x0122, 0x0045, 0x0014 },
                    { 0x004b, 0x008f, 0x00be, 0x0122, 0x0014 }
            };
            int[] expected = { 3, 66, 77 };
            for (int i = 0; i < suffixes.length; i++) {
                int[] instructions = Arrays.copyOf(setup, setup.length + suffixes[i].length);
                System.arraycopy(suffixes[i], 0, instructions, setup.length, suffixes[i].length);
                CapturedRun result = runSyntheticMco(0x70, instructions);
                assertEquals(expected[i], result.exitCode(), "indirect string length, pointer, or content");
                assertEquals("", result.stderr(), "indirect string stderr");
            }
        }
        CapturedRun bounds = runSyntheticMco(0x70, 0x0036, 12, 0, 0x0048, 0x0017);
        assertEquals(1, bounds.exitCode(), "indirect pair read rejects truncated variable");
        assertContains(bounds.stderr(), "exceeds the available region", "indirect pair bounds diagnostic");
    }

    private static void testIndirectLongAdjustments() throws Exception {
        for (int[] test : new int[][] {
                { 0x0072, 0x00a0, 5, 9, 0, 0 },
                { 0x0082, 0x00a0, 5, 9, 1, 1 },
                { 0x007a, 0x00a1, 0xffff, 0, 1, 0 },
                { 0x007e, 0x00a0, 0, 0, -2, -1 }
        }) {
            for (boolean local : new boolean[] { false, true }) {
                int[] setup = local
                        ? new int[] { 0x001c, 0x00a0, 77, 0x0069, 8, 0x003a }
                        : new int[] { 0x00a0, 77, 0x0063, 8, 0, 0x0036, 0, 0 };
                int[] input = { test[1], test[2], 0x00a0, test[3], 0x00bf, 0x005d, test[0] };
                int[] prefix = Arrays.copyOf(setup, setup.length + input.length);
                System.arraycopy(input, 0, prefix, setup.length, input.length);
                int[][] suffixes = {
                        { 0x0048, 0x00be, 0x0107, 0x0014 },
                        { 0x0047, 0x0014 },
                        local ? new int[] { 0x0053, 8, 0x0014 } : new int[] { 0x004c, 8, 0, 0x0014 }
                };
                int[] expected = { test[4], test[5], 77 };
                for (int i = 0; i < suffixes.length; i++) {
                    int[] instructions = Arrays.copyOf(prefix, prefix.length + suffixes[i].length);
                    System.arraycopy(suffixes[i], 0, instructions, prefix.length, suffixes[i].length);
                    CapturedRun result = runSyntheticMco(0x70, instructions);
                    assertEquals(expected[i], result.exitCode(), "64-bit result, pointer, or adjacent byte");
                    assertEquals("", result.stderr(), "64-bit adjustment stderr");
                }
            }
        }
    }

    private static void testIndirectArithmetic() throws Exception {
        for (int[] test : new int[][] {
                { 0x0085, 0x005a, 0x0045, 0x00a0, 0xff, 2, 1 },
                { 0x0086, 0x005b, 0x0046, 0x00a0, 0xffff, 2, 1 },
                { 0x0087, 0x005c, 0x0047, 0x00a1, 0xffff, 2, 1 },
                { 0x008a, 0x005a, 0x0045, 0x00a0, 0, 1, 255 },
                { 0x008b, 0x005b, 0x0046, 0x00a0, 0, 1, 65535 },
                { 0x008c, 0x005c, 0x0047, 0x00a0, 0, 1, -1 }
        }) {
            for (boolean local : new boolean[] { false, true }) {
                int[] point = local ? new int[] { 0x001c, 0x003a } : new int[] { 0x0036, 0, 0 };
                int[] suffix = { test[3], test[4], test[1], 0x00a0, 11,
                        0x00a0, test[5], test[0], test[2], 0x0107, 0x0014 };
                int[] instructions = Arrays.copyOf(point, point.length + suffix.length);
                System.arraycopy(suffix, 0, instructions, point.length, suffix.length);
                CapturedRun result = runSyntheticMco(0x70, instructions);
                assertEquals(test[6] + 11, result.exitCode(), "indirect arithmetic and stack consumption");
                assertEquals("", result.stderr(), "indirect arithmetic stderr");
            }
        }
        for (boolean local : new boolean[] { false, true }) {
            int[] point = local ? new int[] { 0x001c, 0x003a } : new int[] { 0x0036, 0, 0 };
            int[][] cases = {
                    { 0x00a1, 0xffff, 0x00a0, 0, 0x00bf, 0x005d,
                            0x00a0, 2, 0x00a0, 1, 0x00bf, 0x0088, 0x0048, 0x00be, 0x0107, 0x0014 },
                    { 0x00a0, 0, 0x00a0, 1, 0x00bf, 0x005d,
                            0x00a0, 1, 0x00a0, 0, 0x00bf, 0x008d, 0x0048, 0x00be, 0x0107, 0x0014 }
            };
            int[] expected = { 3, -1 };
            for (int i = 0; i < cases.length; i++) {
                int[] instructions = Arrays.copyOf(point, point.length + cases[i].length);
                System.arraycopy(cases[i], 0, instructions, point.length, cases[i].length);
                CapturedRun result = runSyntheticMco(0x70, instructions);
                assertEquals(expected[i], result.exitCode(), "64-bit arithmetic high and low words");
                assertEquals("", result.stderr(), "64-bit arithmetic stderr");
            }
        }
        CapturedRun bounds = runSyntheticMco(0x70, 0x0036, 15, 0, 0x00a0, 1, 0x0086, 0x0017);
        assertEquals(1, bounds.exitCode(), "indirect arithmetic rejects out-of-bounds destination");
        assertContains(bounds.stderr(), "exceeds the available region", "indirect arithmetic bounds diagnostic");
    }

    private static void testAddressLoadsAndStores() throws Exception {
        for (int[] test : new int[][] {
                { 0x0092, 0x008f, 0x34 },
                { 0x0093, 0x0090, 0x1234 },
                { 0x0094, 0x0091, 0x1234 }
        }) {
            for (boolean local : new boolean[] { false, true }) {
                int[] setup = local
                        ? new int[] { 0x001c, 0x00a0, 9, 0x0063, 0, 0, 0x0036, 0, 0,
                                0x00a0, 77, 0x0069, 8 }
                        : new int[] { 0x001c, 0x00a0, 9, 0x0069, 0, 0x003a,
                                0x00a0, 77, 0x0063, 8, 0 };
                int[] address = local ? new int[] { 0x0043, 4, 7 } : new int[] { 0x0038, 4, 0, 7, 0 };
                int[] prefix = concatInstructions(setup, new int[] { 0x00a0, 0x1234 },
                        address, new int[] { test[0] });
                int[][] suffixes = {
                        concatInstructions(address, new int[] { test[1], 0x0014 }),
                        concatInstructions(address, new int[] { test[1], 0x00be, 0x0014 }),
                        concatInstructions(address, new int[] { test[1], 0x0122, 0x0045, 0x0014 }),
                        local ? new int[] { 0x0053, 8, 0x0014 } : new int[] { 0x004c, 8, 0, 0x0014 }
                };
                int[] expected = { test[2], 7, 9, 77 };
                for (int i = 0; i < suffixes.length; i++) {
                    CapturedRun result = runSyntheticMco(0x70, concatInstructions(prefix, suffixes[i]));
                    assertEquals(expected[i], result.exitCode(), "address load/store value or side effect");
                    assertEquals("", result.stderr(), "address load/store stderr");
                }
            }
        }
        CapturedRun bounds = runSyntheticMco(0x70, 0x0038, 15, 0, 2, 0, 0x0090, 0x0017);
        assertEquals(1, bounds.exitCode(), "address load rejects truncated region");
        assertContains(bounds.stderr(), "exceeds the available region", "address load bounds diagnostic");
    }

    private static void testMemoryCopyAndClear() throws Exception {
        int[] setup = { 0x0019, 0x00a0, 9, 0x0069, 0, 0x003a,
                0x00a0, 11, 0x0063, 0, 0, 0x00a0, 22, 0x0063, 1, 0,
                0x00a0, 33, 0x0063, 2, 0, 0x00a0, 44, 0x0063, 3, 0,
                0x00a0, 88, 0x0063, 7, 0 };
        for (int opcode : new int[] { 0x0060, 0x0061, 0x0062 }) {
            int[] copy = { 0x0038, 0, 0, 3, 0, 0x0038, 1, 0, 3, 0, opcode };
            int[] discard = opcode == 0x0062 ? new int[] { 0x0122, 0x0122 } : new int[0];
            for (int[] check : new int[][] { { 1, 11 }, { 2, 22 }, { 3, 33 } }) {
                CapturedRun result = runSyntheticMco(0x70, concatInstructions(setup, copy, discard,
                        new int[] { 0x004c, check[0], 0, 0x0014 }));
                assertEquals(check[1], result.exitCode(), "overlapping memory copy");
                assertEquals("", result.stderr(), "memory copy stderr");
            }
            CapturedRun pointer = runSyntheticMco(0x70, concatInstructions(setup, copy, discard,
                    new int[] { 0x0045, 0x0014 }));
            assertEquals(9, pointer.exitCode(), "memory copy preserves selected pointer");
            assertEquals("", pointer.stderr(), "memory copy pointer stderr");
        }
        for (int[] check : new int[][] { { 0, 22 }, { 1, 33 }, { 2, 44 }, { 3, 44 } }) {
            CapturedRun reverse = runSyntheticMco(0x70, concatInstructions(setup,
                    new int[] { 0x0038, 1, 0, 3, 0, 0x0038, 0, 0, 3, 0, 0x0060,
                            0x004c, check[0], 0, 0x0014 }));
            assertEquals(check[1], reverse.exitCode(), "backward overlapping memory copy");
            assertEquals("", reverse.stderr(), "backward memory copy stderr");
        }
        CapturedRun zero = runSyntheticMco(0x70, concatInstructions(setup,
                new int[] { 0x0038, 0, 0, 0, 0, 0x0038, 1, 0, 2, 0, 0x0060, 0x004c, 1, 0, 0x0014 }));
        assertEquals(22, zero.exitCode(), "zero-length memory copy");
        assertEquals("", zero.stderr(), "zero-length memory copy stderr");
        CapturedRun toLocal = runSyntheticMco(0x70, concatInstructions(setup,
                new int[] { 0x0038, 0, 0, 2, 0, 0x0043, 0, 2, 0x0060, 0x0053, 1, 0x0014 }));
        assertEquals(22, toLocal.exitCode(), "memory copy to local stack");
        assertEquals("", toLocal.stderr(), "memory copy to local stderr");
        CapturedRun fromLocal = runSyntheticMco(0x70, concatInstructions(setup,
                new int[] { 0x00a0, 55, 0x0069, 1, 0x0043, 0, 2, 0x0038, 4, 0, 2, 0,
                        0x0060, 0x004c, 5, 0, 0x0014 }));
        assertEquals(55, fromLocal.exitCode(), "memory copy from local stack");
        assertEquals("", fromLocal.stderr(), "memory copy from local stderr");
        int[] resultCopy = { 0x0038, 0, 0, 3, 0, 0x0038, 4, 0, 4, 0, 0x0062 };
        int[][] suffixes = {
                { 0x0014 }, { 0x0122, 0x00be, 0x0014 },
                { 0x0122, 0x008f, 0x00be, 0x0122, 0x0014 }
        };
        int[] expected = { 3, 1, 88 };
        for (int i = 0; i < suffixes.length; i++) {
            CapturedRun result = runSyntheticMco(0x70, concatInstructions(setup, resultCopy, suffixes[i]));
            assertEquals(expected[i], result.exitCode(), "memory copy result");
            assertEquals("", result.stderr(), "memory copy result stderr");
        }
        CapturedRun truncated = runSyntheticMco(0x70, concatInstructions(setup,
                new int[] { 0x0038, 0, 0, 4, 0, 0x0038, 4, 0, 2, 0, 0x0062, 0x0014 }));
        assertEquals(2, truncated.exitCode(), "memory copy truncates to destination length");
        assertEquals("", truncated.stderr(), "truncated memory copy stderr");
        for (int opcode : new int[] { 0x0075, 0x0076 }) {
            for (int[] check : new int[][] { { 0, 11 }, { 1, 0 }, { 2, 0 }, { 3, 44 } }) {
                CapturedRun result = runSyntheticMco(0x70, concatInstructions(setup,
                        new int[] { 0x0038, 1, 0, 2, 0, opcode, 0x004c, check[0], 0, 0x0014 }));
                assertEquals(check[1], result.exitCode(), "clear preserves neighboring bytes");
                assertEquals("", result.stderr(), "memory clear stderr");
            }
        }
        CapturedRun zeroClear = runSyntheticMco(0x70, concatInstructions(setup,
                new int[] { 0x0038, 1, 0, 0, 0, 0x0075, 0x004c, 1, 0, 0x0014 }));
        assertEquals(22, zeroClear.exitCode(), "zero-length memory clear");
        assertEquals("", zeroClear.stderr(), "zero-length memory clear stderr");
        CapturedRun bounds = runSyntheticMco(0x70, 0x0038, 15, 0, 2, 0, 0x0075, 0x0017);
        assertEquals(1, bounds.exitCode(), "memory clear rejects out-of-bounds destination");
        assertContains(bounds.stderr(), "exceeds the available region", "memory clear bounds diagnostic");
    }

    private static void testIndirectFloatingVariables() throws Exception {
        for (boolean local : new boolean[] { false, true }) {
            for (int[] test : new int[][] {
                    { 0x0089, 0x3ff8, 0x400e },
                    { 0x008e, 0x400e, 0x3ff8 }
            }) {
                int[] setup = local
                        ? new int[] { 0x001c, 0x00a2, 0, test[1], 0x006b, 4,
                                0x00a2, 0, 0x4002, 0x006b, 12, 0x003a, 0x0057, 8 }
                        : new int[] { 0x00a2, 0, test[1], 0x0065, 4, 0,
                                0x00a2, 0, 0x4002, 0x0065, 12, 0,
                                0x0036, 0, 0, 0x0050, 8, 0 };
                int[] read = local ? new int[] { 0x0055, 4 } : new int[] { 0x004e, 4, 0 };
                CapturedRun result = runSyntheticMco(0x70, concatInstructions(setup, new int[] { test[0] },
                        read, new int[] { 0x00a2, 0, test[2], 0x0114, 0x0014 }));
                assertEquals(1, result.exitCode(), "floating variable add/subtract");
                assertEquals("", result.stderr(), "floating variable arithmetic stderr");
            }
            int[] clear = local
                    ? new int[] { 0x001c, 0x00a0, 33, 0x006b, 0, 0x00a2, 0, 0x3ff8, 0x006b, 4,
                            0x003a, 0x0073, 0x0056, 0, 0x00be, 0x0107, 0x0014 }
                    : new int[] { 0x00a0, 33, 0x0065, 0, 0, 0x00a2, 0, 0x3ff8, 0x0065, 4, 0,
                            0x0036, 0, 0, 0x0073, 0x004f, 0, 0, 0x00be, 0x0107, 0x0014 };
            CapturedRun result = runSyntheticMco(0x70, clear);
            assertEquals(0, result.exitCode(), "floating variable clear");
            assertEquals("", result.stderr(), "floating variable clear stderr");
        }
        for (int[] test : new int[][] {
                { 0x0089, 0, 0x80000000, 0, 0x80000000, 0, 0x80000000, -1 },
                { 0x0089, 0, 0x7ff00000, 0, 0x3ff00000, 0, 0x7ff00000, -1 },
                { 0x008e, 0, 0x7ff00000, 0, 0x7ff00000, 0, 0x7ff80000, 0x7ff80000 },
                { 0x0089, 0x1234, 0x7ff80000, 0, 0x3ff00000, 0, 0x7ff80000, 0x7ff80000 },
                { 0x0089, 0, 0x3ff00000, 0, 0x3ca00000, 0, 0x3ff00000, -1 },
                { 0x0089, 1, 0, 1, 0, 2, 0, -1 }
        }) {
            int[] setup = concatInstructions(writeDataWord(0, test[1]), writeDataWord(4, test[2]),
                    writeDataWord(8, test[3]), writeDataWord(12, test[4]),
                    new int[] { 0x0036, 0, 0, 0x0050, 8, 0, test[0] });
            for (int offset : test[7] == -1 ? new int[] { 0, 4 } : new int[] { 4 }) {
                int expected = test[offset == 0 ? 5 : 6];
                int mask = offset == 4 ? test[7] : -1;
                CapturedRun result = runSyntheticMco(0x70, concatInstructions(setup,
                        new int[] { 0x004e, offset, 0, 0x0139, mask & 0xffff, mask >>> 16,
                                0x00a2, expected & 0xffff, expected >>> 16, 0x0114, 0x0014 }));
                assertEquals(1, result.exitCode(), "floating special value or rounding boundary");
                assertEquals("", result.stderr(), "floating special value stderr");
            }
        }
    }

    private static int[] writeDataWord(int offset, int value) {
        return new int[] { 0x00a2, value & 0xffff, value >>> 16, 0x0065, offset, 0 };
    }

    private static int[] concatInstructions(int[]... parts) {
        return Arrays.stream(parts).flatMapToInt(Arrays::stream).toArray();
    }

    private static void testDoubleArray() throws Exception {
        for (int index : new int[] { 1, 3 }) {
            CapturedRun result = runSyntheticMco(0x70,
                    0x00a0, 7, 0x00a0, index, 0x00d5, 0, 0, 3, 0, 0x005c,
                    0x00a0, index, 0x00d5, 0, 0, 3, 0, 0x0047, 0x0014);
            assertEquals(7, result.exitCode(), "array element " + index);
            assertEquals("", result.stderr(), "array stderr");
        }
        for (int index : new int[] { 0, 4 }) {
            CapturedRun result = runSyntheticMco(0x70,
                    0x00a0, index, 0x00d5, 0, 0, 3, 0, 0x0017);
            assertEquals(1, result.exitCode(), "invalid array index " + index);
            assertContains(result.stderr(), "outside 1..3", "array bounds diagnostic");
        }
        CapturedRun neighbors = runSyntheticMco(0x70,
                0x00a0, 7, 0x00a0, 1, 0x00d5, 0, 0, 3, 0, 0x005c,
                0x00a0, 9, 0x00a0, 3, 0x00d5, 0, 0, 3, 0, 0x005c,
                0x00a0, 1, 0x00d5, 0, 0, 3, 0, 0x0047, 0x0014);
        assertEquals(7, neighbors.exitCode(), "writing last element preserves first element");
        assertEquals("", neighbors.stderr(), "neighbor array stderr");
    }

    private static void testGlobalAndLocalArrays() throws Exception {
        for (int[] test : new int[][] {
                { 0x00d3, 1, 0 }, { 0x00d4, 2, 0 }, { 0x00d5, 4, 0 },
                { 0x00d6, 8, 0 }, { 0x00d7, 8, 0 }, { 0x00d8, 3, 0 },
                { 0x00d9, 1, 1 }, { 0x00da, 2, 1 }, { 0x00db, 4, 1 },
                { 0x00dc, 8, 1 }, { 0x00dd, 8, 1 }, { 0x00de, 3, 1 }
        }) {
            boolean local = test[2] == 1;
            boolean variable = test[0] == 0x00d8 || test[0] == 0x00de;
            int[] setup = local
                    ? new int[] { 0x001c, 0x00a0, 33, 0x0069, 0 }
                    : new int[] { 0x00a0, 33, 0x0063, 0, 0 };
            int[] array = local ? new int[] { test[0], 0, 2 } : new int[] { test[0], 0, 0, 2, 0 };
            if (variable) {
                array = concatInstructions(array, local ? new int[] { test[1] } : new int[] { test[1], 0 });
            }
            int[] readElement = local ? new int[] { 0x0053, test[1] }
                    : new int[] { 0x004c, test[1], 0 };
            CapturedRun result = runSyntheticMco(0x70, concatInstructions(setup,
                    new int[] { 0x00a0, 77, 0x00a0, 2 }, array,
                    new int[] { 0x00a0, 55, 0x005a }, readElement, new int[] { 0x0107, 0x0014 }));
            assertEquals(132, result.exitCode(), String.format("array 0x%04X selection and stack", test[0]));
            assertEquals("", result.stderr(), "array selection stderr");
            int[] readFirst = local ? new int[] { 0x0053, 0 } : new int[] { 0x004c, 0, 0 };
            CapturedRun neighbor = runSyntheticMco(0x70, concatInstructions(setup,
                    new int[] { 0x00a0, 2 }, array, new int[] { 0x00a0, 55, 0x005a },
                    readFirst, new int[] { 0x0014 }));
            assertEquals(33, neighbor.exitCode(), "array preserves adjacent element");
            assertEquals("", neighbor.stderr(), "array neighbor stderr");
            for (int index : new int[] { 0, 3 }) {
                CapturedRun invalid = runSyntheticMco(0x70, concatInstructions(
                        local ? new int[] { 0x001c } : new int[0],
                        new int[] { 0x00a0, index }, array, new int[] { 0x0017 }));
                assertEquals(1, invalid.exitCode(), "array rejects invalid index");
                assertContains(invalid.stderr(), "outside 1..2", "array index diagnostic");
            }
        }
        CapturedRun overflow = runSyntheticMco(0x70,
                0x00a0, 2, 0x00d8, 0, 0, 2, 0, 0xffff, 0xffff, 0x0017);
        assertEquals(1, overflow.exitCode(), "array address overflow rejected");
        assertContains(overflow.stderr(), "Array address exceeds supported range", "array overflow diagnostic");
    }

    private static void testConstantArrays() throws Exception {
        int[] tableAddress = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN
                ? new int[] { 0x0100, 0 } : new int[] { 0, 0x0100 };
        for (int opcode = 0x00df; opcode <= 0x00e3; opcode++) {
            int read = opcode == 0x00e3 ? 0x004b : 0x0045;
            int[] tail = opcode == 0x00e3 ? new int[] { read, 0x008f, 0x00be, 0x0122, 0x0014 }
                    : new int[] { read, 0x0014 };
            CapturedRun selected = runSyntheticMco(0x70, constantArrayFixture(opcode, 2, tableAddress, tail));
            assertEquals(77, selected.exitCode(), "constant array selected value " + opcode);
            assertEquals("", selected.stderr(), "constant array selected stderr " + opcode);
            for (int invalid : new int[] { 0, 3 }) {
                CapturedRun outOfBounds = runSyntheticMco(0x70,
                        constantArrayFixture(opcode, invalid, tableAddress, tail));
                assertEquals(1, outOfBounds.exitCode(), "constant array invalid index " + opcode);
                assertContains(outOfBounds.stderr(), "Array index", "constant array invalid index diagnostic");
            }
        }
        int[] rewrite = concatInstructions(new int[] { 0x00a0, 55, 0x005a, 0x00a0, 2, 0x00df },
                tableAddress, new int[] { 0x0045, 0x0014 });
        CapturedRun modified = runSyntheticMco(0x70, constantArrayFixture(0x00df, 2, tableAddress, rewrite));
        assertEquals(55, modified.exitCode(), "constant array writes update M-code");
        assertEquals("", modified.stderr(), "constant array write stderr");

        int[] switchRegion = concatInstructions(new int[] { 0x00a0, 2, 0x00df }, tableAddress,
                new int[] { 0x00a0, 55, 0x005a, 0x0045, 0x0014 });
        CapturedRun restored = runSyntheticMco(0x70,
                constantArrayFixture(0x00df, 1, tableAddress, concatInstructions(
                        new int[] { 0x0036, 0, 0 }, switchRegion)));
        assertEquals(55, restored.exitCode(), "constant access after switching through data region");
        assertEquals("", restored.stderr(), "constant region switch stderr");
    }

    static int[] constantArrayFixture(int opcode, int index, int[] tableAddress, int[] tail) {
        int[] prefix = concatInstructions(new int[] { 0x00a0, index, opcode }, tableAddress, tail);
        int[] instructions = Arrays.copyOf(prefix, 112);
        ByteBuffer table = ByteBuffer.allocate(64).order(ByteOrder.nativeOrder());
        table.putShort((short) 2);
        if (opcode == 0x00e3) {
            table.putInt(0x0120).putInt(0x0130);
            table.position(0x20);
            table.putInt(1).putInt(0).put((byte) 33);
            table.position(0x30);
            table.putInt(1).putInt(0).put((byte) 77);
        } else {
            int width = 1 << (opcode - 0x00df);
            table.put((byte) 33);
            table.position(2 + width);
            table.put((byte) 77);
        }
        for (int offset = 0; offset < table.capacity(); offset += Short.BYTES) {
            instructions[(0x0100 - 0x70 + offset) / 2] = Short.toUnsignedInt(table.getShort(offset));
        }
        return instructions;
    }

    private static int[] mcodeIntWords(int value) {
        int low = value & 0xffff;
        int high = value >>> 16;
        return ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN
                ? new int[] { low, high } : new int[] { high, low };
    }

    private static void testShortTemporaryStructure() throws Exception {
        int[] setup = concatInstructions(new int[] { 0x00a0, 33, 0x0063 }, mcodeIntWords(3),
                new int[] { 0x0038 }, mcodeIntWords(0), mcodeIntWords(10));
        int[] point = concatInstructions(setup, new int[] { 0x00e8 }, mcodeIntWords(3),
                new int[] { 0x0045, 0x0014 });
        CapturedRun data = runSyntheticMco(0x70, point);
        assertEquals(33, data.exitCode(), "temporary data structure member");
        assertEquals("", data.stderr(), "temporary data structure stderr");

        int[] record = concatInstructions(setup, new int[] { 0x00e9 }, mcodeIntWords(3), mcodeIntWords(4));
        CapturedRun length = runSyntheticMco(0x70, concatInstructions(record, new int[] { 0x00be, 0x0014 }));
        assertEquals(4, length.exitCode(), "temporary record size");
        assertEquals("", length.stderr(), "temporary record size stderr");
        CapturedRun content = runSyntheticMco(0x70, concatInstructions(record,
                new int[] { 0x008f, 0x00be, 0x0122, 0x0014 }));
        assertEquals(33, content.exitCode(), "temporary record adjusted address");
        assertEquals("", content.stderr(), "temporary record content stderr");

        int first = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN ? 0x4241 : 0x4142;
        int last = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN ? 0x0043 : 0x4300;
        CapturedRun code = runSyntheticMco(0x70, concatInstructions(
                new int[] { 0x00a4, 3, first, last, 0x00e8 }, mcodeIntWords(1),
                new int[] { 0x0045, 0x0014 }));
        assertEquals(66, code.exitCode(), "temporary M-code structure member");
        assertEquals("", code.stderr(), "temporary M-code structure stderr");

        CapturedRun local = runSyntheticMco(0x70, concatInstructions(
                new int[] { 0x001c, 0x00a0, 33, 0x0069, 3, 0x0043, 0, 10, 0x00e8 },
                mcodeIntWords(3), new int[] { 0x0045, 0x0014 }));
        assertEquals(33, local.exitCode(), "temporary local structure member");
        assertEquals("", local.stderr(), "temporary local structure stderr");
        CapturedRun overflow = runSyntheticMco(0x70, concatInstructions(setup,
                new int[] { 0x00e8 }, mcodeIntWords(-1), new int[] { 0x0017 }));
        assertEquals(1, overflow.exitCode(), "temporary member offset overflow");
        assertContains(overflow.stderr(), "Address offset exceeds", "temporary offset diagnostic");
    }

    private static void testAdditionalLiterals() throws Exception {
        int[] fraction = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN
                ? new int[] { 0x5678, 0x1234 } : new int[] { 0x1234, 0x5678 };
        int[] integer = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN
                ? new int[] { 0x2468, 0x1357 } : new int[] { 0x1357, 0x2468 };
        int[] quad = concatInstructions(new int[] { 0x00a3 }, fraction, integer, new int[] { 0x00be });
        CapturedRun high = runSyntheticMco(0x70, concatInstructions(quad,
                new int[] { 0x0123, 0x00a2 }, fraction, new int[] { 0x0114, 0x0014 }));
        assertEquals(1, high.exitCode(), "quad literal fraction");
        assertEquals("", high.stderr(), "quad literal fraction stderr");
        CapturedRun low = runSyntheticMco(0x70, concatInstructions(quad,
                new int[] { 0x0122, 0x00a2 }, integer, new int[] { 0x0114, 0x0014 }));
        assertEquals(1, low.exitCode(), "quad literal integer");
        assertEquals("", low.stderr(), "quad literal integer stderr");

        int first = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN ? 0x4241 : 0x4142;
        int last = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN ? 0x0043 : 0x4300;
        CapturedRun length = runSyntheticMco(0x70, 0x00a4, 3, first, last, 0x00be, 0x0014);
        assertEquals(3, length.exitCode(), "odd string literal length and following instruction");
        assertEquals("", length.stderr(), "odd string literal stderr");
        CapturedRun content = runSyntheticMco(0x70,
                0x00a4, 3, first, last, 0x008f, 0x00be, 0x0122, 0x0014);
        assertEquals(65, content.exitCode(), "odd string literal first byte");
        assertEquals("", content.stderr(), "odd string content stderr");
        CapturedRun bounds = runSyntheticMco(0x70, 0x00a4, 0xffff, 0x0017);
        assertEquals(1, bounds.exitCode(), "odd string literal outside M-code");
        assertContains(bounds.stderr(), "Invalid M-code byte offset", "odd string literal bounds diagnostic");
    }

    private static void testStringInfo() throws Exception {
        CapturedRun result = runSyntheticMco(0x70,
                0x00a0, 42, 0x00a0, 3, 0x00bf, 0x00be, 0x0107, 0x0014);
        assertEquals(45, result.exitCode(), "string address and length");
        assertEquals("", result.stderr(), "string info stderr");
    }

    private static void testLocalMemory() throws Exception {
        CapturedRun result = runSyntheticMco(0x70,
                0x001a, 0x00a0, 7, 0x006b, 4, 0x00a0, 9, 0x006b, 0,
                0x0055, 4, 0x0014);
        assertEquals(7, result.exitCode(), "local byte offset");
        assertEquals("", result.stderr(), "local access stderr");
        CapturedRun pointed = runSyntheticMco(0x70,
                0x001a, 0x003c, 0x0081, 0x0055, 4, 0x0014);
        assertEquals(1, pointed.exitCode(), "pointed local byte offset");
        assertEquals("", pointed.stderr(), "pointed local stderr");
        for (int[] test : new int[][] {
                { 0x006c, 0x0056, 9 }, { 0x006c, 0x0057, 5 },
                { 0x006d, 0x0056, 5 }, { 0x006d, 0x0057, 9 }
        }) {
            CapturedRun pair = runSyntheticMco(0x70,
                    0x001c, 0x00a0, 5, 0x00a0, 9, 0x00bf, test[0], 4,
                    test[1], 4, 0x00be, 0x0014);
            assertEquals(test[2], pair.exitCode(), "local pair word order");
            assertEquals("", pair.stderr(), "local pair stderr");

            CapturedRun preserved = runSyntheticMco(0x70,
                    0x001c, 0x00a0, 5, 0x00a0, 9, 0x00bf, test[0], 4,
                    0x00a0, 9, 0x0063, 0, 0, 0x0036, 0, 0,
                    test[1], 4, 0x0122, 0x0045, 0x0014);
            assertEquals(9, preserved.exitCode(), "local pair preserves selected address");
            assertEquals("", preserved.stderr(), "local pair address stderr");
        }
        CapturedRun localString = runSyntheticMco(0x70,
                0x001c, 0x00a0, 3, 0x006b, 0, 0x00a0, 1, 0x006b, 4,
                0x00a0, 77, 0x0069, 9, 0x0059, 0, 0x008f, 0x00be, 0x0122, 0x0014);
        assertEquals(77, localString.exitCode(), "local string header and margin");
        assertEquals("", localString.stderr(), "local string stderr");
        CapturedRun localStringPointer = runSyntheticMco(0x70,
                0x001c, 0x00a0, 3, 0x006b, 0, 0x00a0, 1, 0x006b, 4,
                0x00a0, 9, 0x0063, 0, 0, 0x0036, 0, 0, 0x0059, 0,
                0x0122, 0x0045, 0x0014);
        assertEquals(9, localStringPointer.exitCode(), "local string preserves selected address");
        assertEquals("", localStringPointer.stderr(), "local string address stderr");
        StackPointer stack = new StackPointer(new byte[16], 0);
        stack.pushInt32(0, ByteOrder.LITTLE_ENDIAN);
        stack.pushInt32(0, ByteOrder.LITTLE_ENDIAN);
        int address = stack.localAddress(4);
        AccessPointer pointer = new AccessPointer(new byte[16], 0);
        pointer.pointStack(stack, address);
        pointer.writeUnsignedInt(0x12345678, ByteOrder.LITTLE_ENDIAN);
        stack.pushInt32(0, ByteOrder.LITTLE_ENDIAN);
        assertEquals(0x12345678L, pointer.readUnsignedInt(ByteOrder.LITTLE_ENDIAN),
                "local address after stack moves");
        expectThrows(IndexOutOfBoundsException.class, () -> stack.readAddressByte(16));
    }

    private static void testDefaultStructure() throws Exception {
        for (int existing : new int[] { 0, 5 }) {
            byte[] mco = createMco(ByteOrder.nativeOrder(),
                    0x00a0, existing, 0x00a0, 7, 0x00a0, 3, 0x00bf,
                    0x0171, 0x00be, 0x0107, 0x0014);
            writeUnsignedInt(mco, mco.length - McoLoader.FOOTER_SIZE + 24, 32, ByteOrder.nativeOrder());
            try (TempMco fixture = new TempMco(mco)) {
                CapturedRun result = runDispatcher(fixture.path().toString());
                assertEquals("", result.stderr(), "default structure stderr");
                assertEquals(existing == 0 ? 10 : 5, result.exitCode(), "default structure choice");
            }
        }
    }

    private static void testStringInstance() throws Exception {
        CapturedRun ascii = runSyntheticMco(0x70,
                0x00a5, 2, ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN ? 0x4241 : 0x4142,
                0x0165, 0, 0, 4, 0,
                0x0052, 0, 0, 0x008f, 0x0014);
        assertEquals("", ascii.stderr(), "string instance stderr");
        assertEquals(65, ascii.exitCode(), "string instance first byte");
        CapturedRun boundary = runSyntheticMco(0x70,
                0x00a5, 2, ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN ? 0xa082 : 0x82a0,
                0x0165, 0, 0, 1, 0,
                0x0052, 0, 0, 0x00be, 0x0014);
        assertEquals("", boundary.stderr(), "string boundary stderr");
        assertEquals(0, boundary.exitCode(), "truncation preserves Shift-JIS character");
    }

    private static CapturedRun runSyntheticMco(int locTarget, int... instructions) throws Exception {
        try (TempMco fixture = new TempMco(createMcoWithLoc(ByteOrder.nativeOrder(), locTarget, instructions))) {
            return runDispatcher(fixture.path().toString());
        }
    }

    private static byte[] createMco(ByteOrder fileOrder, int... instructions) {
        return createMco(fileOrder, true, instructions);
    }

    private static byte[] createMco(ByteOrder fileOrder, boolean includeEdi, int... instructions) {
        return createMcoWithLoc(fileOrder, 0x70, includeEdi, instructions);
    }

    static byte[] createMcoWithLoc(ByteOrder fileOrder, int locTarget, int... instructions) {
        return createMcoWithLoc(fileOrder, locTarget, true, instructions);
    }

    private static byte[] createMcoWithLoc(ByteOrder fileOrder, int locTarget, boolean includeEdi,
            int... instructions) {
        int requiredSize = 0x70 + instructions.length * Short.BYTES;
        int mcodeSize = Math.max(0x78, (requiredSize + 7) & ~7);
        byte[] mcode = new byte[mcodeSize];
        for (int index = 0; index < instructions.length; index++) {
            writeUnsignedShort(mcode, 0x70 + index * Short.BYTES, instructions[index],
                    ByteOrder.nativeOrder());
        }
        byte[] locTable = new byte[Integer.BYTES];
        writeUnsignedInt(locTable, 0, locTarget, ByteOrder.nativeOrder());
        return encodeMco(fileOrder, mcode, locTable, Set.of(), includeEdi);
    }

    private static byte[] encodeMco(ByteOrder fileOrder, byte[] nativeMcode, byte[] nativeLocTable,
            Set<Integer> longValueOffsets, boolean includeEdi) {
        boolean needsEdi = fileOrder != ByteOrder.nativeOrder();
        byte[] fileMcode = nativeMcode.clone();
        byte[] fileLocTable = nativeLocTable.clone();
        byte[] endianInfo = needsEdi && includeEdi ? new byte[nativeMcode.length / 8] : new byte[0];
        if (needsEdi) {
            for (int wordOffset = 0; wordOffset < nativeMcode.length; wordOffset += Short.BYTES) {
                int code = longValueOffsets.contains(wordOffset) ? 2 : 1;
                boolean continuation = wordOffset > 0 && longValueOffsets.contains(wordOffset - Short.BYTES);
                if (continuation) {
                    code = 0;
                } else {
                    reverse(fileMcode, wordOffset, code == 2 ? Integer.BYTES : Short.BYTES);
                }
                if (includeEdi) {
                    int wordIndex = wordOffset / Short.BYTES;
                    endianInfo[wordIndex / 4] |= (byte) (code << (6 - 2 * (wordIndex % 4)));
                }
            }
            for (int offset = 0; offset < fileLocTable.length; offset += Integer.BYTES) {
                reverse(fileLocTable, offset, Integer.BYTES);
            }
        }

        int payloadLength = fileMcode.length + fileLocTable.length + endianInfo.length;
        byte[] result = new byte[payloadLength + McoLoader.FOOTER_SIZE];
        System.arraycopy(fileMcode, 0, result, 0, fileMcode.length);
        System.arraycopy(fileLocTable, 0, result, fileMcode.length, fileLocTable.length);
        System.arraycopy(endianInfo, 0, result, fileMcode.length + fileLocTable.length, endianInfo.length);
        writeFooter(result, fileOrder, fileMcode.length, fileLocTable.length);
        return result;
    }

    private static void writeFooter(byte[] file, ByteOrder order, int mcodeSize, int locTableSize) {
        int footer = file.length - McoLoader.FOOTER_SIZE;
        file[footer] = 'M';
        file[footer + 1] = 'C';
        file[footer + 2] = (byte) (order == ByteOrder.BIG_ENDIAN ? 0x20 : 0);
        file[footer + 3] = (byte) (McoLoader.MAJOR_VERSION << 4);
        ByteBuffer info = ByteBuffer.wrap(file, footer + 4, McoLoader.FOOTER_SIZE - 4).order(order);
        info.putShort((short) 1);
        info.putShort((short) 0);
        info.putInt(mcodeSize);
        info.putInt(locTableSize);
        info.putInt(16);
        info.put((byte) McoLoader.RUNTIME_NUMBER);
        info.put((byte) 0);
        info.putShort((short) McoLoader.SERIAL_NUMBER);
        info.putInt(16);
        info.putInt(16);
    }

    private static void writeUnsignedShort(byte[] bytes, int offset, int value, ByteOrder order) {
        ByteBuffer.wrap(bytes, offset, Short.BYTES).order(order).putShort((short) value);
    }

    private static void writeUnsignedInt(byte[] bytes, int offset, long value, ByteOrder order) {
        ByteBuffer.wrap(bytes, offset, Integer.BYTES).order(order).putInt((int) value);
    }

    private static void reverse(byte[] bytes, int offset, int length) {
        for (int left = offset, right = offset + length - 1; left < right; left++, right--) {
            byte value = bytes[left];
            bytes[left] = bytes[right];
            bytes[right] = value;
        }
    }

    private static void testMcodePointer() throws Exception {
        MCodePointer bigEndian = new MCodePointer(new byte[] { 0x12, 0x34, 0x56, 0x78 }, 0);
        assertEquals(0x1234, bigEndian.readUnsignedWord(ByteOrder.BIG_ENDIAN), "big-endian word");
        assertEquals(2, bigEndian.position(), "big-endian next position");
        assertEquals(0x7856, bigEndian.readUnsignedWord(ByteOrder.LITTLE_ENDIAN), "little-endian word");
        assertEquals(4, bigEndian.position(), "little-endian next position");
        expectThrows(IndexOutOfBoundsException.class,
                () -> new MCodePointer(new byte[] { 0x01 }, 0).readUnsignedWord(ByteOrder.BIG_ENDIAN));
    }

    private static void testLocTablePointer() throws Exception {
        byte[] values = {
                0x12, 0x34, 0x56, 0x78,
                0x78, 0x56, 0x34, 0x12
        };
        LocTablePointer bigEndian = new LocTablePointer(values, 0);
        assertEquals(0x12345678L, bigEndian.readUnsignedInt(ByteOrder.BIG_ENDIAN), "big-endian LOC value");
        LocTablePointer littleEndian = new LocTablePointer(values, 4);
        assertEquals(0x12345678L, littleEndian.readUnsignedInt(ByteOrder.LITTLE_ENDIAN),
                "little-endian LOC value");
        expectThrows(IndexOutOfBoundsException.class, () -> new LocTablePointer(values, 2));
        expectThrows(IndexOutOfBoundsException.class, () -> new LocTablePointer(values, 8)
                .readUnsignedInt(ByteOrder.LITTLE_ENDIAN));
    }

    private static void testMemoryAndStackPointers() throws Exception {
        AccessPointer access = new AccessPointer(new byte[1], 0);
        access.writeByte(0xFE);
        access.seek(0);
        assertEquals(0xFE, access.readUnsignedByte(), "unsigned data byte");
        expectThrows(IndexOutOfBoundsException.class, access::readUnsignedByte);

        MCodePointer code = new MCodePointer(new byte[] { 1, 2, 3, 4, 5, 6 }, 0);
        access.pointMcode(code, 1);
        assertEquals(0x0302, access.readUnsignedShort(ByteOrder.LITTLE_ENDIAN), "M-code access word");
        access.writeUnsignedInt(0x12345678, ByteOrder.LITTLE_ENDIAN);
        assertEquals(0x12345678L, access.readUnsignedInt(ByteOrder.LITTLE_ENDIAN), "M-code access double");
        assertEquals(0x78, code.readUnsignedByteAt(1), "M-code write is shared");
        assertEquals(0, code.position(), "M-code access preserves instruction position");
        code.appendBytes(new byte[] { 7, 8 });
        assertEquals(0x12345678L, access.readUnsignedInt(ByteOrder.LITTLE_ENDIAN),
                "M-code access follows appended storage");
        expectThrows(IndexOutOfBoundsException.class, () -> access.pointMcode(code, 8));
        assertEquals(0x12345678L, access.readUnsignedInt(ByteOrder.LITTLE_ENDIAN),
                "failed M-code selection preserves the previous access");
        access.seek(0);
        assertEquals(0xfe, access.peekUnsignedByte(), "switch from M-code to data");

        StackPointer stack = new StackPointer(new byte[4], 1);
        stack.pushUnsignedWord(0x1234, ByteOrder.BIG_ENDIAN);
        assertEquals(0x1234, stack.popUnsignedWord(ByteOrder.BIG_ENDIAN), "stack word");
        byte[] littleEndianBytes = new byte[Short.BYTES];
        StackPointer littleEndianStack = new StackPointer(littleEndianBytes, 0);
        littleEndianStack.pushUnsignedWord(0x1234, ByteOrder.LITTLE_ENDIAN);
        assertEquals((byte) 0x34, littleEndianBytes[0], "little-endian stack low byte");
        assertEquals((byte) 0x12, littleEndianBytes[1], "little-endian stack high byte");
        assertEquals(0x1234, littleEndianStack.popUnsignedWord(ByteOrder.LITTLE_ENDIAN),
                "little-endian stack word");
        stack.pushByte(0xFE);
        stack.reset();
        assertEquals(1, stack.position(), "stack reset position");
        expectThrows(IndexOutOfBoundsException.class, stack::popUnsignedByte);
        stack.pushUnsignedWord(0x1234, ByteOrder.BIG_ENDIAN);
        stack.pushByte(0x56);
        assertEquals(4, stack.position(), "stack position at capacity");
        expectThrows(IndexOutOfBoundsException.class, () -> stack.pushByte(0x78));

        byte[] writableStackBytes = new byte[2 * Integer.BYTES];
        StackPointer writableStack = new StackPointer(writableStackBytes, 0);
        writableStack.pushInt32(0x12345678, ByteOrder.LITTLE_ENDIAN);
        writableStack.pushInt32(0, ByteOrder.LITTLE_ENDIAN);
        writableStack.setInt32(1, 0x87654321, ByteOrder.LITTLE_ENDIAN);
        assertEquals(0x87654321, writableStack.peekInt32(1, ByteOrder.LITTLE_ENDIAN),
                "updated stack slot");
    }

    private static void testStackMargin() throws Exception {
        StackPointer stack = new StackPointer(new byte[48], 32, 32);
        assertEquals(true, stack.isAtInitialPosition(), "initial stack position");
        assertEquals(0, stack.popInt32(ByteOrder.LITTLE_ENDIAN), "zero-initialized margin");
        stack.pushInt32(0x12345678, ByteOrder.LITTLE_ENDIAN);
        int address = stack.localAddress(0);
        assertEquals(0x78, stack.readAddressByte(address), "addressed margin byte");
        assertEquals(0x12345678, stack.popInt32(ByteOrder.LITTLE_ENDIAN), "margin retains written value");
        for (int i = 0; i < 7; i++) {
            stack.popInt32(ByteOrder.LITTLE_ENDIAN);
        }
        assertEquals(0, stack.position(), "margin boundary");
        expectThrows(IndexOutOfBoundsException.class, () -> stack.popInt32(ByteOrder.LITTLE_ENDIAN));
        stack.reset();
        assertEquals(true, stack.isAtInitialPosition(), "reset restores logical empty position");
        for (int i = 0; i < 4; i++) {
            stack.pushInt32(i, ByteOrder.LITTLE_ENDIAN);
        }
        expectThrows(IndexOutOfBoundsException.class, () -> stack.pushInt32(0, ByteOrder.LITTLE_ENDIAN));
    }

    private static void testDispatcherRejectsInvalidMco() throws Exception {
        try (TempMco fixture = new TempMco(new byte[McoLoader.FOOTER_SIZE])) {
            CapturedRun result = runDispatcher(fixture.path().toString());
            assertEquals(1, result.exitCode(), "invalid MCO exit code");
            assertEquals("", result.stdout(), "invalid MCO stdout");
            assertContains(result.stderr(), "Illegal M-code mark", "diagnostic");
        }
    }

    private static void testHelloMco() throws Exception {
        Path fixture = Path.of("tests", "fixtures", "hello.mco").toAbsolutePath().normalize();
        CapturedRun result = runDispatcher(fixture.toString());
        assertEquals(0, result.exitCode(), "hello MCO exit code");
        assertEquals("Hello by mind8", result.stdout(), "hello MCO stdout");
        assertEquals("", result.stderr(), "hello MCO stderr");
    }

    private static void testMissingInput() throws Exception {
        CapturedRun result = runDispatcher();
        assertEquals(1, result.exitCode(), "missing input exit code");
        assertContains(result.stderr(), "Specify exactly one MCO file path", "missing-input diagnostic");
    }

    private static CapturedRun runDispatcher(String... args) throws Exception {
        PrintStream originalOut = System.out;
        PrintStream originalErr = System.err;
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ByteArrayOutputStream error = new ByteArrayOutputStream();
        int exitCode;
        try (PrintStream capturedOut = new PrintStream(output, true, StandardCharsets.UTF_8);
                PrintStream capturedErr = new PrintStream(error, true, StandardCharsets.UTF_8)) {
            System.setOut(capturedOut);
            System.setErr(capturedErr);
            exitCode = Dispatcher.run(args);
        } finally {
            System.setOut(originalOut);
            System.setErr(originalErr);
        }
        return new CapturedRun(exitCode, output.toString(StandardCharsets.UTF_8),
                error.toString(StandardCharsets.UTF_8));
    }

    private static <T extends Throwable> void expectThrows(Class<T> expected, TestAction action) throws Exception {
        try {
            action.run();
        } catch (Exception actual) {
            if (expected.isInstance(actual)) {
                return;
            }
            throw new AssertionError("expected " + expected.getSimpleName() + " but got " + actual, actual);
        }
        throw new AssertionError("expected " + expected.getSimpleName() + " but nothing was thrown");
    }

    private static void assertEquals(Object expected, Object actual, String description) {
        if (!expected.equals(actual)) {
            throw new AssertionError(description + ": expected " + expected + " but got " + actual);
        }
    }

    private static void assertContains(String actual, String expectedPart, String description) {
        if (!actual.contains(expectedPart)) {
            throw new AssertionError(description + " did not contain [" + expectedPart + "]: " + actual);
        }
    }

    private static void assertArrayEquals(byte[] expected, byte[] actual, String description) {
        if (!java.util.Arrays.equals(expected, actual)) {
            throw new AssertionError(description + ": byte arrays differ");
        }
    }

    private record TestCase(String name, TestAction action) {
    }

    private record McoMutation(String name, java.util.function.Consumer<byte[]> mutation) {
    }

    private record CapturedRun(int exitCode, String stdout, String stderr) {
    }

    @FunctionalInterface
    private interface TestAction {
        void run() throws Exception;
    }

    private static final class TempMco implements AutoCloseable {
        private final Path directory;
        private final Path path;

        private TempMco(byte[] bytes) throws IOException {
            this(bytes, "fixture.mco");
        }

        private TempMco(byte[] bytes, String filename) throws IOException {
            directory = Files.createTempDirectory("mind8dispatcher-test-");
            path = directory.resolve(filename);
            Files.write(path, bytes);
        }

        private Path path() {
            return path;
        }

        @Override
        public void close() throws IOException {
            Files.deleteIfExists(path);
            Files.deleteIfExists(directory);
        }
    }
}
