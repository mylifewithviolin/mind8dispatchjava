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
    private static boolean inProcessJava;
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
            new TestCase("selection and numeric cases use signed relative branch tables",
                    RegressionTests::testScalarCases),
            new TestCase("string cases match bytes and skip literal padding",
                    RegressionTests::testStringCases),
            new TestCase("subtraction preserves operand order", RegressionTests::testSubtract),
            new TestCase("integer comparison and division follow signed arithmetic", RegressionTests::testNumeric),
            new TestCase("floating arithmetic and comparisons preserve IEEE values and operand order",
                    RegressionTests::testFloatingArithmetic),
            new TestCase("floating conversions truncate and reject undefined integer casts",
                    RegressionTests::testFloatingConversions),
            new TestCase("floating math functions preserve operands, stack shape, and IEEE special values",
                    RegressionTests::testFloatingMath),
            new TestCase("integer arithmetic and stack operations follow C contracts",
                    RegressionTests::testAdditionalIntegerOperations),
            new TestCase("bitwise, byte order, and pack operations preserve stack shape",
                    RegressionTests::testBitwiseOperations),
            new TestCase("word halves and pair packing retain all bits and clear scalar fractions",
                    RegressionTests::testWordHalves),
            new TestCase("logical shifts consume a 16-bit count and retain the fraction",
                    RegressionTests::testVariableShifts),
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
            new TestCase("raw fill and transfer consume scalar lengths and preserve overlapping data",
                    RegressionTests::testRawMemoryOperations),
            new TestCase("indirect floating variables use double word order",
                    RegressionTests::testIndirectFloatingVariables),
            new TestCase("four-byte arrays use one-based bounded indices", RegressionTests::testDoubleArray),
            new TestCase("global and local arrays select bounded elements across widths",
                    RegressionTests::testGlobalAndLocalArrays),
            new TestCase("constant arrays select and modify M-code elements",
                    RegressionTests::testConstantArrays),
            new TestCase("short temporary structure accesses preserve address regions",
                    RegressionTests::testShortTemporaryStructure),
            new TestCase("indexed structures consume dimensions and retain record metadata",
                    RegressionTests::testIndexedStructures),
            new TestCase("quad and odd string literals retain value and instruction alignment",
                    RegressionTests::testAdditionalLiterals),
            new TestCase("selected, code, stack and data-area addresses preserve regions and metadata",
                    RegressionTests::testCoreAddresses),
            new TestCase("floating constants retain IEEE word order and lower stack values",
                    RegressionTests::testFloatingConstants),
            new TestCase("debug word stores and signed quad formatting retain C memory side effects",
                    RegressionTests::testDebugMemory),
            new TestCase("debug displays preserve byte truncation, raw output and text modes",
                    RegressionTests::testDebugDisplays),
            new TestCase("floating displays follow C rounding, exponents and special values",
                    RegressionTests::testFloatingDisplays),
            new TestCase("floating string formatting preserves capacity, headers and lower values",
                    RegressionTests::testFloatingStrings),
            new TestCase("C numeric prefixes preserve end pointers, unsigned lengths and memory",
                    RegressionTests::testFloatingParsing),
            new TestCase("Windows CRT and API constants push zero-fraction quads without consuming values",
                    RegressionTests::testPlatformConstants),
            new TestCase("floating remainder follows fmod operand order and signed zero",
                    RegressionTests::testFloatingRemainder),
            new TestCase("C reserved empty entries preserve data, return stack and selected memory",
                    RegressionTests::testReservedEntries),
            new TestCase("GMT32 UTC decomposition preserves calendar fields and lower stack values",
                    RegressionTests::testUtcTime),
            new TestCase("sleep consumes unsigned milliseconds and process IDs remain stable",
                    RegressionTests::testRuntimeOperations),
            new TestCase("Winsock fd_set operations preserve arrays, duplicates and full-set boundaries",
                    RegressionTests::testSocketSets),
            new TestCase("string information composition preserves length", RegressionTests::testStringInfo),
            new TestCase("local memory uses stable byte addresses", RegressionTests::testLocalMemory),
            new TestCase("default structure replaces null only", RegressionTests::testDefaultStructure),
            new TestCase("string instances preserve content and character boundaries",
                    RegressionTests::testStringInstance),
            new TestCase("string metadata, capacity queries, and clear aliases preserve their contracts",
                    RegressionTests::testStringMetadata),
            new TestCase("string storage modes share C truncation, padding, and overlap behavior",
                    RegressionTests::testStringStorage),
            new TestCase("head and tail string limits retain descriptors and report modifications",
                    RegressionTests::testStringLimits),
            new TestCase("string append, prepend, and space fill preserve capacity and character contracts",
                    RegressionTests::testStringEdits),
            new TestCase("string alignment, raw header setters, and uppercase conversion follow C layout",
                    RegressionTests::testStringLayout),
            new TestCase("single byte and character cuts update all three string storage forms",
                    () -> checkStringCuts(0x018f, 0x01a6)),
            new TestCase("byte and character sequence cuts preserve slices, unsigned counts, and boundaries",
                    RegressionTests::testStringSequenceCuts),
            new TestCase("string splits exclude the separator and preserve zero and out-of-range positions",
                    () -> checkStringCuts(0x01b9, 0x01be)),
            new TestCase("C whitespace and word extraction preserve all string storage forms",
                    RegressionTests::testStringWhitespace),
            new TestCase("character counts, endpoints, positions, and slices use C byte boundaries",
                    RegressionTests::testStringQueries),
            new TestCase("character and byte searches preserve positions and successful-search remainder",
                    RegressionTests::testStringSearches),
            new TestCase("string comparisons distinguish byte, character, and filename ordering",
                    RegressionTests::testStringComparisons),
            new TestCase("character predicates and conversions preserve C truncation and scalar fractions",
                    RegressionTests::testCharacterScalars),
            new TestCase("descriptor sizes and retained empty predicates preserve addresses and lower values",
                    RegressionTests::testStringSizes),
            new TestCase("stack string cuts modify the original descriptor and retain returned slices",
                    () -> checkStringCuts(0x018f, 0x01c4, true)),
            new TestCase("stack whitespace and Mind words preserve comment and separator contracts",
                    RegressionTests::testStackStringWhitespace),
            new TestCase("stack character and slice queries retain their source descriptor",
                    () -> checkStringQueries(true)),
            new TestCase("stack searches retain the source and update the successful-search remainder",
                    RegressionTests::testStackStringSearches),
            new TestCase("string differences retain C endpoints and clamp negative differences",
                    RegressionTests::testStringDifferences),
            new TestCase("byte slices consume their source and retain unsigned limits",
                    RegressionTests::testByteSlices),
            new TestCase("Unicode character descriptors preserve scalar storage and fractions",
                    RegressionTests::testUnicodeCharacterDescriptor),
            new TestCase("Unicode limits round only truncated lengths and preserve odd originals",
                    RegressionTests::testUnicodeLimits),
            new TestCase("Unicode storage and append operations preserve C byte capacities",
                    RegressionTests::testUnicodeStorageAndEdits),
            new TestCase("Unicode cuts and splits preserve odd byte lengths and unsigned multiplication",
                    RegressionTests::testUnicodeCuts),
            new TestCase("Unicode queries preserve code units, odd endpoints and retained descriptors",
                    RegressionTests::testUnicodeQueries),
            new TestCase("Unicode searches ignore incomplete code units and retain successful-search state",
                    RegressionTests::testUnicodeSearches),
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
        inProcessJava = args.length == 1 && args[0].equals("--in-process-java");
        if (args.length != 0 && !inProcessJava) {
            throw new IllegalArgumentException("Optional argument: --in-process-java");
        }
        System.out.println(inProcessJava ? "Java fixture mode: in-process Dispatcher.run (no Java subprocess coverage)"
                : "Java fixture mode: separate process");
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
        assertContains(audit, "| 0x0030 | zzPointNull | - | UNREGISTERED |",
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
        byte[] mco = createMcoWithLoc(ByteOrder.nativeOrder(), 0x70, instructions, 64);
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

    private static int[] quadLiteral(int integer, int fraction) {
        return concatInstructions(new int[] { 0x00a3 }, mcodeIntWords(fraction), mcodeIntWords(integer));
    }

    static int[] wordHalvesFixture(int opcode, int observation) {
        int[] input = opcode == 0x00bc
                ? concatInstructions(quadLiteral(0x12345678, 0x11223344), quadLiteral(0x89abcdef, 0x55667788))
                : quadLiteral(0x12345678, 0x89abcdef);
        int high = opcode == 0x00ba ? 0x89abcdef : opcode == 0x00bb ? 0 : 0x12345678;
        int low = opcode == 0x00b9 || opcode == 0x00ba ? 0 : 0x89abcdef;
        int expected = observation >= 2 ? 0 : observation == 0 ? high : low;
        return concatInstructions(input, new int[] { opcode },
                opcode == 0x00bd ? new int[0] : new int[] { 0x00bd },
                new int[] { (observation & 1) == 0 ? 0x0122 : 0x0123 },
                observation >= 2 ? new int[] { 0x00be, 0x0123 } : new int[0],
                new int[] { 0x00a2 }, mcodeIntWords(expected), new int[] { 0x0114, 0x0014 });
    }

    private static void testWordHalves() throws Exception {
        for (int opcode = 0x00b9; opcode <= 0x00bd; opcode++) {
            for (int observation = 0; observation < 4; observation++) {
                CapturedRun result = runSyntheticMco(0x70, wordHalvesFixture(opcode, observation));
                assertEquals(1, result.exitCode(), "word halves " + opcode + "/" + observation);
                assertEquals("", result.stderr(), "word halves stderr");
            }
        }
    }

    static int[] variableShiftFixture(int opcode, int count, int expected, boolean fraction) {
        return concatInstructions(quadLiteral(0x80000001, 37), new int[] { 0x00a2 }, mcodeIntWords(count),
                new int[] { opcode }, fraction ? new int[] { 0x00be, 0x0123 } : new int[0],
                new int[] { 0x00a2 }, mcodeIntWords(fraction ? 37 : expected),
                new int[] { 0x0114, 0x0014 });
    }

    private static void testVariableShifts() throws Exception {
        for (int[] test : new int[][] {
                { 0x0132, 0, 0x80000001 }, { 0x0132, 1, 2 }, { 0x0132, 31, 0x80000000 },
                { 0x0133, 0, 0x80000001 }, { 0x0133, 1, 0x40000000 }, { 0x0133, 31, 1 },
                { 0x0132, 0x10001, 2 }, { 0x0133, 0x10001, 0x40000000 }
        }) {
            for (boolean fraction : new boolean[] { false, true }) {
                CapturedRun result = runSyntheticMco(0x70, variableShiftFixture(test[0], test[1], test[2], fraction));
                assertEquals(1, result.exitCode(), "variable shift value/fraction");
                assertEquals("", result.stderr(), "variable shift stderr");
            }
        }
        for (int opcode : new int[] { 0x0132, 0x0133 }) {
            for (int count : new int[] { 32, -1 }) {
                CapturedRun invalid = runSyntheticMco(0x70, variableShiftFixture(opcode, count, 0, false));
                assertEquals(1, invalid.exitCode(), "undefined shift rejected");
                assertContains(invalid.stderr(), "Shift count outside defined 32-bit range", "shift diagnostic");
            }
        }
    }

    private static void testReferenceFixture(String name) throws Exception {
        if (inProcessJava) {
            CapturedBytes result = runDispatcherBytes("--reference-output",
                    Path.of("tests", "fixtures", name + ".mco").toString());
            assertEquals(0, result.exitCode(), name + " in-process exit code");
            assertEquals(0, result.stderr().length, name + " in-process stderr");
            assertArrayEquals(Files.readAllBytes(Path.of("tests", "fixtures", "reference", name + ".stdout.txt")),
                    result.stdout(), name + " in-process reference output");
            return;
        }
        Path directory = Files.createTempDirectory("mind8-fixture-");
        Path stdout = directory.resolve("stdout");
        Path stderr = directory.resolve("stderr");
        try {
            Path java = Path.of(System.getProperty("java.home"), "bin",
                    System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java");
            Process process = new ProcessBuilder(java.toString(), "-XX:ActiveProcessorCount=2", "-Xmx128m",
                     "-cp", System.getProperty("java.class.path"),
                    "mind8dispacher.Main", "--reference-output",
                    Path.of("tests", "fixtures", name + ".mco").toString())
                    .redirectOutput(stdout.toFile()).redirectError(stderr.toFile()).start();
            if (!process.waitFor(30, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                process.waitFor();
                throw new AssertionError(name + " timed out after 30 seconds; stderr="
                        + new String(Files.readAllBytes(stderr), StandardCharsets.UTF_8));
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

    private static int[] rawMemorySetup() {
        return new int[] { 0x00a0, 77, 0x0019, 0x00a0, 9, 0x0069, 0, 0x003a,
                0x00a0, 11, 0x0063, 0, 0, 0x00a0, 22, 0x0063, 1, 0,
                0x00a0, 33, 0x0063, 2, 0, 0x00a0, 44, 0x0063, 3, 0 };
    }

    static int[] rawMemoryFixture(int opcode, int source, int target, int length, int observation) {
        int[] input = opcode == 0x013e ? new int[] { 0x00a1, 0x01fe }
                : new int[] { 0x0038, source, 0, 13, 0 };
        int[] result = observation == 8 ? new int[0] : observation == 9 ? new int[] { 0x0045 }
                : new int[] { 0x004c, observation, 0 };
        return concatInstructions(rawMemorySetup(), input, new int[] { 0x0038, target, 0, 13, 0, 0x00a2 },
                mcodeIntWords(length), new int[] { opcode }, result, new int[] { 0x0014 });
    }

    private static void testRawMemoryOperations() throws Exception {
        for (int opcode : new int[] { 0x013e, 0x013f, 0x0140 }) {
            int[] expected = opcode == 0x013e ? new int[] { 11, 254, 254, 44 } : new int[] { 11, 11, 22, 33 };
            for (int observation : new int[] { 0, 1, 2, 3, 8, 9 }) {
                CapturedRun result = runNumericMco(rawMemoryFixture(opcode, 0, 1,
                        opcode == 0x013e ? 2 : 3, observation));
                assertEquals(observation == 8 ? 77 : observation == 9 ? 9 : expected[observation],
                        result.exitCode(), "raw memory contents/stack/pointer");
                assertEquals("", result.stderr(), "raw memory stderr");
            }
            CapturedRun zero = runNumericMco(rawMemoryFixture(opcode, 0, 1, 0, 1));
            assertEquals(22, zero.exitCode(), "zero-length raw operation");
            assertEquals("", zero.stderr(), "zero-length raw operation stderr");
            CapturedRun invalidLength = runNumericMco(rawMemoryFixture(opcode, 0, 1, -1, 1));
            assertContains(invalidLength.stderr(), "Memory length exceeds supported range",
                    "unsigned raw length diagnostic");
            CapturedRun invalidTarget = runNumericMco(rawMemoryFixture(opcode, 0, 15, 2, 1));
            assertContains(invalidTarget.stderr(), "exceeds the available region", "raw target bounds diagnostic");
        }
        for (int opcode : new int[] { 0x013f, 0x0140 }) {
            int[] expected = { 22, 33, 44, 44 };
            for (int i = 0; i < expected.length; i++) {
                CapturedRun reverse = runNumericMco(rawMemoryFixture(opcode, 1, 0, 3, i));
                assertEquals(expected[i], reverse.exitCode(), "reverse raw overlap");
                assertEquals("", reverse.stderr(), "reverse raw overlap stderr");
            }
            CapturedRun invalidSource = runNumericMco(rawMemoryFixture(opcode, 15, 0, 2, 0));
            assertContains(invalidSource.stderr(), "exceeds the available region", "raw source bounds diagnostic");
            for (int[] source : new int[][] { { 0x0043, 0, 13 }, { 0x00a4, 1, 55 } }) {
                CapturedRun crossRegion = runNumericMco(concatInstructions(rawMemorySetup(),
                        new int[] { 0x00a0, 55, 0x0069, 0 }, source,
                        new int[] { 0x0038, 4, 0, 13, 0, 0x00a0, 1, opcode, 0x004c, 4, 0, 0x0014 }));
                assertEquals(55, crossRegion.exitCode(), "raw transfer from local/M-code");
                assertEquals("", crossRegion.stderr(), "cross-region transfer stderr");
            }
            CapturedRun toLocal = runNumericMco(concatInstructions(rawMemorySetup(),
                    new int[] { 0x0038, 1, 0, 13, 0, 0x0043, 0, 13, 0x00a0, 1,
                            opcode, 0x0053, 0, 0x0014 }));
            assertEquals(22, toLocal.exitCode(), "raw transfer to local memory");
            assertEquals("", toLocal.stderr(), "raw transfer to local stderr");
        }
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

    static int[] instructionsWithIntTable(int[] code, int address, int... values) {
        int tableIndex = (address - 0x70) / Short.BYTES;
        if (tableIndex < code.length) {
            throw new IllegalArgumentException("Table overlaps instructions");
        }
        int[] result = Arrays.copyOf(code, tableIndex + values.length * 2);
        for (int i = 0; i < values.length; i++) {
            System.arraycopy(mcodeIntWords(values[i]), 0, result, tableIndex + i * 2, 2);
        }
        return result;
    }

    static int[] indexedStructureFixture(int opcode, int observation) {
        boolean local = opcode == 0x00e6 || opcode == 0x00e7;
        boolean temporary = opcode == 0x00ea || opcode == 0x00eb;
        boolean record = (opcode & 1) != 0;
        int target = temporary ? 6 : 11;
        int[] setup = local
                ? new int[] { 0x001c, 0x00a0, 77, 0x0069, target, 0x00a0, 55, 0x0069, 0, 0x003a }
                : concatInstructions(new int[] { 0x00a0, 77, 0x0063 }, mcodeIntWords(target),
                        new int[] { 0x00a0, 55, 0x0063 }, mcodeIntWords(0),
                        new int[] { 0x0036 }, mcodeIntWords(0));
        int[] parent = temporary
                ? concatInstructions(new int[] { 0x0038 }, mcodeIntWords(2), mcodeIntWords(14))
                : new int[0];
        int[] indices = temporary ? new int[] { 0x00a0, 2 } : new int[] { 0x00a0, 2, 0x00a0, 3 };
        int[] tail = !record ? new int[] { 0x0045, 0x0014 }
                : observation == 1 ? new int[] { 0x00be, 0x0014 }
                : observation == 2 ? new int[] { 0x0122, 0x0045, 0x0014 }
                : new int[] { 0x008f, 0x00be, 0x0122, 0x0014 };
        int[] code = concatInstructions(setup, parent, indices, new int[] { opcode }, mcodeIntWords(0x0180),
                local ? new int[] { 1 } : new int[0], tail);
        int[] table = local ? new int[] { 3, 2, 2, 6, 0, 4 }
                : temporary ? new int[] { 1, 3, 3, 0, 4 } : new int[] { 1, 3, 2, 2, 6, 0, 4 };
        return instructionsWithIntTable(code, 0x0180, table);
    }

    private static void testIndexedStructures() throws Exception {
        for (int opcode : new int[] { 0x00e4, 0x00e5, 0x00e6, 0x00e7, 0x00ea, 0x00eb }) {
            for (int observation = 0; observation < ((opcode & 1) == 0 ? 1 : 3); observation++) {
                CapturedRun result = runSyntheticMco(0x70, indexedStructureFixture(opcode, observation));
                assertEquals(observation == 1 ? 4 : observation == 2 ? 55 : 77, result.exitCode(),
                        "indexed structure value/size/pointer " + opcode + "/" + observation);
                assertEquals("", result.stderr(), "indexed structure stderr " + opcode);
            }
            int[] invalid = indexedStructureFixture(opcode, 0);
            int call = 0;
            while (invalid[call] != opcode) {
                call++;
            }
            for (int index : new int[] { 0, 4 }) {
                invalid[call - 1] = index;
                CapturedRun rejected = runSyntheticMco(0x70, invalid);
                assertEquals(1, rejected.exitCode(), "structure index rejected " + opcode);
                assertContains(rejected.stderr(), "Structure index", "structure index diagnostic");
            }
        }
        for (int opcode : new int[] { 0x00e4, 0x00e6 }) {
            boolean local = opcode == 0x00e6;
            int[] setup = local ? new int[] { 0x001c, 0x00a0, 31, 0x0069, 1 }
                    : concatInstructions(new int[] { 0x00a0, 31, 0x0063 }, mcodeIntWords(1));
            int[] noDimensions = concatInstructions(setup, new int[] { opcode }, mcodeIntWords(0x0180),
                    local ? new int[] { 1 } : new int[0], new int[] { 0x0045, 0x0014 });
            CapturedRun scalar = runSyntheticMco(0x70, instructionsWithIntTable(noDimensions, 0x0180,
                    local ? new int[] { 0 } : new int[] { 1, 0 }));
            assertEquals(31, scalar.exitCode(), "structure without indices " + opcode);
            assertEquals("", scalar.stderr(), "structure without indices stderr");
        }
        int[] wrapped = concatInstructions(
                new int[] { 0x001c, 0x00a0, 29, 0x0069, 1, 0x00a0, 2, 0x00e6 },
                mcodeIntWords(0x0180), new int[] { 1, 0x0045, 0x0014 });
        CapturedRun localWrap = runSyntheticMco(0x70,
                instructionsWithIntTable(wrapped, 0x0180, 2, 0x10000, 0));
        assertEquals(29, localWrap.exitCode(), "local structure offset wraps to 16 bits");
        assertEquals("", localWrap.stderr(), "local structure wrap stderr");

        int[] truncated = concatInstructions(new int[] { 0x00a0, 1, 0x00e4 }, mcodeIntWords(0x0180));
        CapturedRun missingEnd = runSyntheticMco(0x70,
                instructionsWithIntTable(truncated, 0x0180, 0, 1, 1, 1));
        assertEquals(1, missingEnd.exitCode(), "structure table without terminator");
        assertContains(missingEnd.stderr(), "M-code read exceeds", "structure table truncation diagnostic");
        int[] badOffset = concatInstructions(new int[] { 0x00e4 }, mcodeIntWords(0x0180));
        CapturedRun overflow = runSyntheticMco(0x70,
                instructionsWithIntTable(badOffset, 0x0180, 0x40000000, 0));
        assertEquals(1, overflow.exitCode(), "structure tagged offset rejected");
        assertContains(overflow.stderr(), "Structure offset exceeds", "structure offset diagnostic");

        for (int opcode : new int[] { 0x00ea, 0x00eb }) {
            for (boolean codeRegion : new boolean[] { true, false }) {
                int first = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN ? 0x4241 : 0x4142;
                int second = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN ? 0x4443 : 0x4344;
                int[] parent = codeRegion ? new int[] { 0x00a5, 4, first, second }
                        : new int[] { 0x001c, 0x00a0, 66, 0x0069, 3, 0x0043, 0, 8 };
                int[] tail = opcode == 0x00ea ? new int[] { 0x0045, 0x0014 }
                        : new int[] { 0x008f, 0x00be, 0x0122, 0x0014 };
                int[] code = concatInstructions(parent, new int[] { 0x00a0, 1, 0x00a0, 2, opcode },
                        mcodeIntWords(0x0180), tail);
                int[] instructions = instructionsWithIntTable(code, 0x0180,
                        codeRegion ? 0 : 2, 2, 1, 2, 2, 0, 1);
                byte[] fixture = createMcoWithLoc(ByteOrder.nativeOrder(), 0x70, instructions);
                writeUnsignedInt(fixture, fixture.length - McoLoader.FOOTER_SIZE + 24, 32, ByteOrder.nativeOrder());
                try (TempMco mco = new TempMco(fixture)) {
                    CapturedRun result = runDispatcher(mco.path().toString());
                    assertEquals(66, result.exitCode(), "multidimensional temporary structure " + opcode);
                    assertEquals("", result.stderr(), "multidimensional temporary structure stderr");
                }
            }
        }
    }

    static int[] scalarCaseFixture(int opcode, int value) {
        int[] code = concatInstructions(new int[] { 0x00a0, 7, 0x00a2 }, mcodeIntWords(value),
                new int[] { opcode, 0x0140 - 0x7c });
        int[] result = Arrays.copyOf(code, (0x0148 - 0x70) / 2);
        int table = (0x0140 - 0x70) / 2;
        result[table] = 3;
        for (int i = 0; i < 3; i++) {
            int target = 0x0100 + i * 0x10;
            int[] body = new int[] { 0x00a0, (i + 1) * 11, 0x0107, 0x0014 };
            if (opcode != 0x00f9 && i < 2) {
                body = concatInstructions(mcodeIntWords(i == 0 ? -5 : 10), body);
            }
            System.arraycopy(body, 0, result, (target - 0x70) / 2, body.length);
            result[table + 1 + i] = (target - (opcode == 0x00f9 ? 0x0142 : 0x0142 + i * 2)) & 0xffff;
        }
        return result;
    }

    private static void testScalarCases() throws Exception {
        for (int[] test : new int[][] {
                { 0x00f9, 1, 18 }, { 0x00f9, 2, 29 }, { 0x00f9, 3, 40 },
                { 0x00fa, -5, 18 }, { 0x00fa, 10, 29 }, { 0x00fa, 9, 40 },
                { 0x00fb, Integer.MIN_VALUE, 18 }, { 0x00fb, -5, 18 },
                { 0x00fb, -4, 29 }, { 0x00fb, 0, 29 }, { 0x00fb, 10, 29 },
                { 0x00fb, 11, 40 }, { 0x00fb, Integer.MAX_VALUE, 40 }
        }) {
            CapturedRun result = runSyntheticMco(0x70, scalarCaseFixture(test[0], test[1]));
            assertEquals(test[2], result.exitCode(), "scalar case target " + test[0] + "/" + test[1]);
            assertEquals("", result.stderr(), "scalar case stderr");
        }
        for (int value : new int[] { 0, -1, 4 }) {
            CapturedRun rejected = runSyntheticMco(0x70, scalarCaseFixture(0x00f9, value));
            assertEquals(1, rejected.exitCode(), "select index rejected");
            assertContains(rejected.stderr(), "Select index", "select index diagnostic");
        }
        for (int opcode : new int[] { 0x00f9, 0x00fa, 0x00fb }) {
            int[] empty = scalarCaseFixture(opcode, 1);
            empty[(0x0140 - 0x70) / 2] = 0;
            CapturedRun rejected = runSyntheticMco(0x70, empty);
            assertEquals(1, rejected.exitCode(), "empty branch table rejected");
            assertContains(rejected.stderr(), "at least one entry", "empty branch table diagnostic");
        }
        int[] backward = Arrays.copyOf(scalarCaseFixture(0x00f9, 2), (0x0190 - 0x70) / 2);
        System.arraycopy(backward, 0, backward, (0x0180 - 0x70) / 2, 7);
        backward[(0x018c - 0x70) / 2] = (0x0140 - 0x018c) & 0xffff;
        backward[0] = 0x002e;
        backward[1] = 0x0180 - 0x72;
        CapturedRun negativeTable = runSyntheticMco(0x70, backward);
        assertEquals(29, negativeTable.exitCode(), "backward selection table");
        assertEquals("", negativeTable.stderr(), "backward selection table stderr");

        int[] unaligned = scalarCaseFixture(0x00f9, 1);
        unaligned[(0x0142 - 0x70) / 2] |= 1;
        CapturedRun target = runSyntheticMco(0x70, unaligned);
        assertEquals(1, target.exitCode(), "unaligned case target");
        assertContains(target.stderr(), "Invalid M-code byte offset", "unaligned target diagnostic");
    }

    static int[] stringCaseFixture(byte[] input) {
        int[] literal = new int[(input.length + 1) / 2];
        byte[] padded = Arrays.copyOf(input, literal.length * 2);
        for (int i = 0; i < literal.length; i++) {
            literal[i] = Short.toUnsignedInt(ByteBuffer.wrap(padded, i * 2, 2)
                    .order(ByteOrder.nativeOrder()).getShort());
        }
        int[] prefix = concatInstructions(new int[] { 0x00a0, 7,
                (input.length & 1) == 0 ? 0x00a5 : 0x00a4, input.length }, literal,
                new int[] { 0x00fc, 0 });
        prefix[prefix.length - 1] = 0x0160 - (0x70 + (prefix.length - 1) * 2);
        int[] result = Arrays.copyOf(prefix, (0x016a - 0x70) / 2);
        int table = (0x0160 - 0x70) / 2;
        result[table] = 4;
        byte[][] labels = { { 'A' }, { 'B', 'C' }, {} };
        for (int i = 0; i < 4; i++) {
            int address = 0x0100 + i * 0x10;
            int offset = (address - 0x70) / 2;
            if (i < labels.length) {
                byte[] label = labels[i];
                result[offset++] = label.length;
                if (label.length != 0) {
                    result[offset++] = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN
                            ? label[0] | (label.length == 1 ? 0 : label[1] << 8)
                            : (label[0] << 8) | (label.length == 1 ? 0 : label[1]);
                }
            }
            int[] body = { 0x00a0, (i + 1) * 11, 0x0107, 0x0014 };
            System.arraycopy(body, 0, result, offset, body.length);
            result[table + 1 + i] = (address - (0x0162 + i * 2)) & 0xffff;
        }
        return result;
    }

    private static void testStringCases() throws Exception {
        String[] inputs = { "A", "BC", "", "B", "BCX", "a" };
        int[] expected = { 18, 29, 40, 51, 51, 51 };
        for (int i = 0; i < inputs.length; i++) {
            CapturedRun result = runSyntheticMco(0x70,
                    stringCaseFixture(inputs[i].getBytes(StandardCharsets.US_ASCII)));
            assertEquals(expected[i], result.exitCode(), "string case " + inputs[i]);
            assertEquals("", result.stderr(), "string case stderr");
        }
        int[] truncated = stringCaseFixture(new byte[] { 'A' });
        truncated[(0x0100 - 0x70) / 2] = 0xffff;
        CapturedRun invalid = runSyntheticMco(0x70, truncated);
        assertEquals(1, invalid.exitCode(), "string case truncated literal");
        assertContains(invalid.stderr(), "Invalid M-code byte offset", "string case truncation diagnostic");
    }

    static int[] floatingLiteral(double value) {
        long bits = Double.doubleToRawLongBits(value);
        int high = (int) (bits >>> 32);
        int low = (int) bits;
        return concatInstructions(new int[] { 0x00a3 },
                mcodeIntWords(ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN ? low : high),
                mcodeIntWords(ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN ? high : low));
    }

    static int[] coreAddressFixture(int opcode, int variant, int observation) {
        int[] setup = { 0x00a0, 77, 0x00a0, 55, 0x0063, 3, 0, 0x0036, 3, 0 };
        if (variant == 1) {
            setup = concatInstructions(setup, new int[] { 0x001a, 0x00a0, 55, 0x006b, 0, 0x003a });
        } else if (variant == 2) {
            setup = concatInstructions(setup, new int[] { 0x0037, 0x0140, 0 });
        }
        int[] operation = opcode == 0x0034 ? new int[] { opcode, 0xfffe, 0xffff }
                : opcode == 0x0035 ? new int[] { 0x0038, 3, 0, 5, 0, opcode }
                : opcode == 0x0037 ? new int[] { opcode, 0x0140, 0, 0x0033 }
                : opcode == 0x0039 ? new int[] { opcode, 0x0140, 0, 0xfffe, 0xffff }
                : new int[] { opcode };
        int[] observe = observation == 0 ? new int[] { 0x008f }
                : observation == 1 ? new int[] { 0x00ba } : new int[] { 0x0122 };
        if (opcode == 0x00b6 || opcode == 0x00b7) {
            setup = opcode == 0x00b6 ? new int[] { 0x00a0, 77, 0x00a0, 13 }
                    : new int[] { 0x00a0, 77, 0x001c };
            observe = observation == 0 ? new int[] { 0x00be, 0x010a } : new int[] { 0x0122 };
        } else if (opcode == 0x00b8) {
            setup = new int[] { 0x00a0, 77, 0x00a0, 55, 0x0063, 0, 0 };
        }
        int[] code = concatInstructions(setup, operation, observe, new int[] { 0x0014 });
        code = Arrays.copyOf(code, 112);
        code[(0x0140 - 0x70) / 2] = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN ? 55 : 55 << 8;
        return code;
    }

    private static void testCoreAddresses() throws Exception {
        for (int opcode : new int[] { 0x0033, 0x0034, 0x0035, 0x0037, 0x0039, 0x00b6, 0x00b7, 0x00b8 }) {
            for (int variant = 0; variant < (opcode == 0x0033 || opcode == 0x0034 ? 3 : 1); variant++) {
                for (int observation = 0; observation < (opcode == 0x00b6 || opcode == 0x00b7 ? 2 : 3); observation++) {
                    int expected = opcode == 0x00b6 || opcode == 0x00b7
                            ? (observation == 0 ? -16 : opcode == 0x00b6 ? 13 : 77)
                            : observation == 0 ? 55 : observation == 2 ? 77
                                    : opcode == 0x0034 || opcode == 0x0039 ? -2 : opcode == 0x00b8 ? 16 : 0;
                    CapturedRun result = runNumericMco(coreAddressFixture(opcode, variant, observation));
                    assertEquals("", result.stderr(), "core address stderr");
                    assertEquals(expected, result.exitCode(), "core address " + opcode + "/" + variant + "/" + observation);
                }
            }
        }
        CapturedRun invalid = runNumericMco(0x0037, 0xffff, 0xffff, 0x0017);
        assertContains(invalid.stderr(), "Address offset exceeds supported range", "code address guard");
    }

    static int[] floatingConstantFixture(int opcode, int observation) {
        return concatInstructions(new int[] { 0x00a0, 77, opcode },
                observation == 0 ? new int[] { 0x00be, 0x0122 }
                        : observation == 1 ? new int[] { 0x00ba } : new int[] { 0x0122 },
                new int[] { 0x0014 });
    }

    private static void testFloatingConstants() throws Exception {
        long[] bits = { 0x0000000000000000L, 0x3ff0000000000000L, 0x4005bf0a8b145769L,
                0x3ff71547652b82feL, 0x3fdbcb7b1526e50eL, 0x3fe62e42fefa39efL, 0x40026bb1bbb55516L,
                0x400921fb54442d18L, 0x3ff921fb54442d18L, 0x3fe921fb54442d18L, 0x3fd45f306dc9c883L,
                0x3fe45f306dc9c883L, 0x3ff20dd750429b6dL, 0x3ff6a09e667f3bcdL, 0x3fe6a09e667f3bcdL };
        for (int index = 0; index < bits.length; index++) {
            int high = (int) (bits[index] >>> 32);
            int low = (int) bits[index];
            for (int observation = 0; observation < 3; observation++) {
                CapturedRun result = runNumericMco(floatingConstantFixture(0x00a7 + index, observation));
                assertEquals("", result.stderr(), "floating constant stderr");
                int integer = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN ? high : low;
                int fraction = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN ? low : high;
                assertEquals(observation == 0 ? integer : observation == 1 ? fraction : 77,
                        result.exitCode(), "floating constant words and stack");
            }
        }
    }

    static int[] debugWordStoreFixture(int variant, int observation) {
        int[] values = { 0x41, 0x1234, 0x123400ff, -1, 0 };
        int[] observe = observation == 0 ? new int[] { 0x004d, 3, 0 }
                : observation == 1 ? new int[] { 0x004c, 2, 0 }
                : observation == 2 ? new int[] { 0x004c, 5, 0 }
                : observation == 3 ? new int[] { 0x0045 } : new int[0];
        return concatInstructions(new int[] { 0x00a0, 77, 0x00a0, 127, 0x0038, 0, 0, 16, 0,
                        0x00a0, 16, 0x013e, 0x0036, 2, 0 },
                quadLiteral(values[variant], 123), new int[] { 0x0038, 3, 0, 1, 0, 0x0035, 0x00c0 },
                observe, new int[] { 0x0014 });
    }

    static int[] signedQuadStringFixture(int variant, int observation) {
        int[] low = { 0x12345678, -1, 0, -1, 0x12345678, 123 };
        int[] high = { 0, -1, 0x80000000, 0x7fffffff, 0, 0 };
        int[] target = variant == 4 ? concatInstructions(new int[] { 0x00b6 }, quadLiteral(0, 0),
                        new int[] { 0x01ec })
                : new int[] { 0x0039, 0x0120, 0, variant == 5 ? 0 : 32, 0 };
        int[] observe = observation == 0 ? new int[] { 0x00be }
                : observation == 1 ? new int[] { 0x008f, 0x00be, 0x0122 }
                : observation == 2 ? new int[] { 0x00be, 0x0107, 0x008f }
                : observation == 3 ? new int[] { 0x0122, 0x0045 }
                : new int[] { 0x00c1 };
        int[] code = concatInstructions(new int[] { 0x00a0, 77, 0x00a0, 55, 0x0063, 3, 0, 0x0036, 3, 0 },
                quadLiteral(low[variant], high[variant]), target, new int[] { 0x00ca }, observe,
                new int[] { 0x0014 });
        return Arrays.copyOf(code, 112);
    }

    static String signedQuadText(int variant) {
        return new String[] { "305419896", "-1", "-9223372036854775808", "9223372036854775807", "0", "123" }[variant];
    }

    private static void testDebugMemory() throws Exception {
        int[] stored = { 0x1141, 0x1234, 0x11ff, 0xffff, 0x1100 };
        for (int variant = 0; variant < stored.length; variant++) {
            for (int observation = 0; observation < 5; observation++) {
                CapturedRun result = runNumericMco(debugWordStoreFixture(variant, observation));
                assertEquals("", result.stderr(), "debug word store stderr");
                assertEquals(observation == 0 ? stored[variant] : observation == 4 ? 77 : 127,
                        result.exitCode(), "debug word store and neighbors");
            }
        }
        for (int variant = 0; variant < 6; variant++) {
            String text = signedQuadText(variant);
            for (int observation = 0; observation < 5; observation++) {
                CapturedRun result = runNumericMco(signedQuadStringFixture(variant, observation));
                assertEquals("", result.stderr(), "quad string stderr");
                assertEquals(observation == 0 ? text.length() : observation == 1 ? text.charAt(0)
                        : observation == 2 ? 0 : observation == 3 ? 55 : 77,
                        result.exitCode(), "quad string memory and stack");
                assertEquals(observation == 4 ? text : "", result.stdout(), "quad string contents");
            }
        }
    }

    static int[] debugDisplayFixture(int opcode, int variant) {
        int[] argument = opcode == 0x00c2
                ? stringLiteral(variant == 0 ? new byte[] { 'A', 0, '"', 'B' }
                        : variant == 1 ? new byte[] { (byte) 0x82, (byte) 0xa0, '\n' } : new byte[0])
                : opcode == 0x00c3 ? quadLiteral(new int[] { 0x10041, 0x182a0, 0, 0x010a }[variant], 123)
                : opcode == 0x00c4 ? (variant == 0 ? new int[0]
                        : new int[] { 0x00a0, 1, 0x00a0, 0x8000, 0x0298 })
                : opcode == 0x00c9 ? quadLiteral(new int[] { 0x12345678, -1, 0, -1 }[variant],
                        new int[] { 0, -1, 0x80000000, 0x7fffffff }[variant])
                : quadLiteral(variant == 0 ? 0x123456ab : -1, 0x76543210);
        return concatInstructions(new int[] { 0x00a0, 77 }, argument, new int[] { opcode, 0x0014 });
    }

    static byte[] debugDisplayExpected(int opcode, int variant) {
        if (opcode == 0x00c2) {
            return variant == 0 ? new byte[] { '"', 'A', 0, '"', 'B', '"' }
                    : variant == 1 ? new byte[] { '"', (byte) 0x82, (byte) 0xa0, '\r', '\n', '"' }
                            : new byte[] { '"', '"' };
        }
        if (opcode == 0x00c3) {
            return switch (variant) {
                case 0 -> new byte[] { 'A' };
                case 1 -> new byte[] { (byte) 0x82, (byte) 0xa0 };
                case 2 -> new byte[] { 0 };
                default -> new byte[] { 1, '\r', '\n' };
            };
        }
        if (opcode == 0x00c4) {
            return variant == 0 ? new byte[] { '\r', '\n' } : new byte[] { '\n' };
        }
        String text = opcode == 0x00c9 ? signedQuadText(variant)
                : opcode == 0x00ce ? (variant == 0 ? "123456AB|76543210" : "FFFFFFFF|76543210")
                : new String[][] { { "B", "F" }, { "AB", "FF" }, { "56AB", "FFFF" },
                        { "123456AB", "FFFFFFFF" } }[opcode - 0x00c5][variant];
        return text.getBytes(StandardCharsets.US_ASCII);
    }

    private static void testDebugDisplays() throws Exception {
        for (int opcode : new int[] { 0x00c2, 0x00c3, 0x00c4, 0x00c5, 0x00c6, 0x00c7,
                0x00c8, 0x00c9, 0x00ce }) {
            int variants = opcode == 0x00c2 ? 3 : opcode == 0x00c3 || opcode == 0x00c9 ? 4 : 2;
            for (int variant = 0; variant < variants; variant++) {
                try (TempMco fixture = new TempMco(createMcoWithLoc(ByteOrder.nativeOrder(), 0x70,
                        debugDisplayFixture(opcode, variant), 64))) {
                    CapturedBytes result = runDispatcherBytes(fixture.path().toString());
                    assertEquals(77, result.exitCode(), "debug display preserves lower stack");
                    assertArrayEquals(new byte[0], result.stderr(), "debug display stderr");
                    assertArrayEquals(debugDisplayExpected(opcode, variant), result.stdout(), "debug display bytes");
                }
            }
        }
    }

    static int[] floatingDisplayFixture(int opcode, int variant) {
        double[] values = { 2.5, 3.5, 1.005, -0.0, 12.5, 9.999, Double.MIN_VALUE,
                Double.MAX_VALUE, Double.NaN, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY,
                Double.longBitsToDouble(0xfff8000000000000L), 1.25, -2.5,
                0.1, 1.005, 1.2345678901234567, 1.0, Double.NEGATIVE_INFINITY, Double.NaN,
                Double.longBitsToDouble(0x7ff0000000000001L), Double.longBitsToDouble(0xfff0000000000001L),
                Double.longBitsToDouble(0x7ff8000000000001L), Double.longBitsToDouble(0xfff8000000000001L) };
        int[] precision = { 0, 0, 2, 3, -1, 2, 6, 2, 4, 0, 2, 2, 1, 0, 20, 20, 20, 20, 6, 6, 6, 6, 6, 6 };
        return concatInstructions(new int[] { 0x00a0, 77 }, floatingLiteral(values[variant]),
                quadLiteral(precision[variant], 123), new int[] { opcode, 0x0014 });
    }

    static String floatingDisplayText(int opcode, int variant) {
        String[] fixed = { "3", "4", "1.00", "-0.000", "12.500000", "10.00", "0.000000",
                "17976931348623157" + "0".repeat(292) + ".00",
                "1.#QNB", "-1", "1.#J", "-1.#J", "1.3", "-3",
                "0.10000000000000001000", "1.00499999999999990000", "1.23456789012345670000",
                "1.00000000000000000000", "-1.#INF00", "1.#QNAN0",
                "1.#QNAN0", "-1.#QNAN0", "1.#QNAN0", "-1.#QNAN0" };
        String[] exponential = { "3e+000", "4e+000", "1.00e+000", "-0.000e+000", "1.250000e+001",
                "1.00e+001", "4.940656e-324", "1.80e+308", "1.#QNBe+000", "-1e+000", "1.#Je+000",
                "-1.#Je+000", "1.3e+000", "-3e+000", "1.00000000000000010000e-001",
                "1.00499999999999990000e+000", "1.23456789012345670000e+000",
                "1.00000000000000000000e+000", "-1.#INF00e+000", "1.#QNAN0e+000",
                "1.#QNAN0e+000", "-1.#QNAN0e+000", "1.#QNAN0e+000", "-1.#QNAN0e+000" };
        return (opcode == 0x00cb ? fixed : exponential)[variant];
    }

    static int floatingStringCapacity(int variant) {
        return variant == 5 || variant >= 11 ? 5 : variant == 6 ? 1 : 32;
    }

    static String floatingStringText(int variant) {
        return new String[] { "1.3", "     1.3", "1.3     ", "   -0.00", "1.00e+001",
                "123.", "", "0", "1.#QO", "      1", "1.250000", "1.25", "    " }[variant];
    }

    static int[] floatingStringFixture(int variant, int observation) {
        double[] values = { 1.25, 1.25, 1.25, -0.0, 9.999, 123.5, 12.5, 123.5,
                Double.NaN, Double.POSITIVE_INFINITY, 1.25, 1.25, 1.25 };
        int[] widths = { 0, 8, -8, 8, 0, 0, 0, 0, 0, 7, 0, 0, 10000 };
        int[] precision = { 1, 1, 1, 2, 2, 2, 2, 0, 3, 0, -1, 10000, 1 };
        int capacity = floatingStringCapacity(variant);
        int[] target = variant == 7
                ? new int[] { 0x00b6, 0x0035, 0x00a0, 16, 0x0107, 0x00a0, 32, 0x00bc }
                : new int[] { 0x0039, 0x0300, 0, capacity, 0 };
        int[] observe = observation == 0 ? new int[] { 0x00c1 }
                : observation == 1 ? new int[] { 0x00be }
                : observation == 2 ? new int[] { 0x0122, 0x0037, 0x0304, 0, 0x0047 }
                : observation == 3 ? new int[] { 0x00be, 0x0107, 0x008f }
                : observation == 4 ? new int[] { 0x0122, 0x0045 }
                : new int[] { 0x0122, 0x0037, 0x0308 + capacity, 0, 0x0045 };
        int[] code = concatInstructions(new int[] { 0x00a0, 77, 0x00a0, 55, 0x0063, 3, 0, 0x0036, 3, 0 },
                floatingLiteral(values[variant]), quadLiteral(widths[variant], 111),
                quadLiteral(precision[variant], 222), target, new int[] { 0x00a0, variant == 4 ? 1 : 0, 0x00cd },
                observe, new int[] { 0x0014 });
        code = Arrays.copyOf(code, 400);
        Arrays.fill(code, (0x0300 - 0x70) / 2, code.length, 0x7f7f);
        return code;
    }

    private static void testFloatingDisplays() throws Exception {
        for (int opcode : new int[] { 0x00cb, 0x00cc }) {
            for (int variant = 0; variant < 24; variant++) {
                CapturedRun result = runNumericMco(floatingDisplayFixture(opcode, variant));
                assertEquals("", result.stderr(), "floating display stderr");
                assertEquals(77, result.exitCode(), "floating display lower value");
                assertEquals(floatingDisplayText(opcode, variant), result.stdout(), "floating display text");
            }
        }
    }

    private static void testFloatingStrings() throws Exception {
        for (int variant = 0; variant < 13; variant++) {
            for (int observation = 0; observation < (variant == 7 ? 2 : 6); observation++) {
                CapturedRun result = runNumericMco(floatingStringFixture(variant, observation));
                assertEquals("", result.stderr(), "floating string stderr");
                assertEquals(observation == 1 ? floatingStringText(variant).length()
                        : observation == 2 || observation == 3 ? 0
                        : observation == 4 ? 55 : observation == 5 ? 127 : 77,
                        result.exitCode(), "floating string memory and lower value");
                assertEquals(observation == 0 ? floatingStringText(variant) : "", result.stdout(),
                        "floating string contents");
            }
        }
        int[] invalid = floatingStringFixture(0, 0);
        for (int index = 0; index < invalid.length - 4; index++) {
            if (invalid[index] == 0x0039 && invalid[index + 1] == 0x0300) {
                invalid[index + 3] = 0;
                break;
            }
        }
        CapturedRun result = runNumericMco(invalid);
        assertEquals(1, result.exitCode(), "zero-capacity floating target rejected");
        assertContains(result.stderr(), "Floating string capacity", "floating capacity diagnostic");
    }

    static String floatingParseInput(int variant) {
        return new String[] { " \t-12.5e+2tail", "1e+rest", ".5!", "  +.", "-0suffix", "1\0.5",
                "INF", "nan(payload)", "0x1.8p+2!", "1e309", "1e-4000", "", "\u00a012.5",
                "1D2", "00012.50x", "\r\n\f\u000b +2.5e-1z", "-1e-4000", "1.#INF",
                "  0x10", "1e", "  -Infinity", "2.2250738585072014e-308",
                "4.9406564584124654e-324", "1.7976931348623157e308", "  +42.0xyz", "-0e-4000" }[variant];
    }

    static int floatingParseExpected(int variant, int observation) {
        double[] values = { -1250.0, 1, 0.5, 0, -0.0, 1, 0, 0, 0,
                Double.POSITIVE_INFINITY, 0, 0, 0, 100, 12.5, 0.25, 0, 1,
                0, 1, 0, Double.MIN_NORMAL, Double.MIN_VALUE, Double.MAX_VALUE, 42, -0.0 };
        int[] consumed = { 10, 1, 2, 0, 2, 1, 0, 0, 1, 5, 7, 0, 0, 3, 8, 12, 8, 2,
                3, 1, 0, 23, 23, 22, 7, 8 };
        long bits = Double.doubleToRawLongBits(values[variant]);
        int high = (int) (bits >>> 32);
        int low = (int) bits;
        return observation == 0 ? (ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN ? high : low)
                : observation == 1 ? (ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN ? low : high)
                : observation == 2 ? variant == 24 ? 127 : consumed[variant]
                : observation == 3 || observation == 4 ? 127 : observation == 5 ? 55 : 77;
    }

    static int[] floatingParseFixture(int variant, int observation) {
        int[] endPointer = variant == 24 ? new int[] { 0x00a0, 0 }
                : new int[] { 0x0038, 3, 0, 4, 0, 0x0035 };
        int[] observe = observation == 0 ? new int[] { 0x00be, 0x0122 }
                : observation == 1 ? new int[] { 0x00ba }
                : observation == 2 ? concatInstructions(new int[] { 0x0122 },
                        variant == 24 ? new int[] { 0x004c, 3, 0 }
                                : concatInstructions(new int[] { 0x004e, 3, 0 },
                                        new int[] { 0x0039, 0x0300, 0, 0, 0, 0x0035, 0x010a }))
                : observation == 3 || observation == 4
                        ? new int[] { 0x0122, 0x004c, observation == 3 ? 2 : 7, 0 }
                : observation == 5 ? new int[] { 0x0122, 0x0045 } : new int[] { 0x0122 };
        int[] code = concatInstructions(new int[] { 0x00a0, 77, 0x00a0, 127,
                        0x0038, 0, 0, 16, 0, 0x00a0, 16, 0x013e,
                        0x00a0, 55, 0x0063, 12, 0, 0x0036, 12, 0,
                        0x0039, 0x0300, 0, variant == 24 ? 0 : 0xffff, variant == 24 ? 0 : 0xffff },
                endPointer, new int[] { 0x00a6 }, observe, new int[] { 0x0014 });
        code = Arrays.copyOf(code, 400);
        byte[] input = floatingParseInput(variant).getBytes(StandardCharsets.ISO_8859_1);
        for (int index = 0; index < input.length; index++) {
            int shift = (ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN ? index % 2 : 1 - index % 2) * 8;
            code[(0x0300 - 0x70 + index) / 2] |= Byte.toUnsignedInt(input[index]) << shift;
        }
        return code;
    }

    private static void testFloatingParsing() throws Exception {
        for (int variant = 0; variant < 26; variant++) {
            for (int observation = 0; observation < 7; observation++) {
                CapturedRun result = runNumericMco(floatingParseFixture(variant, observation));
                assertEquals("", result.stderr(), "floating prefix stderr");
                assertEquals(floatingParseExpected(variant, observation), result.exitCode(),
                        "floating prefix " + variant + "/" + observation);
            }
        }
        int[] invalid = { 0x0039, 0xffff, 0x3fff, 0, 0, 0x00a0, 0, 0x00a6, 0x0017 };
        CapturedRun result = runNumericMco(invalid);
        assertEquals(1, result.exitCode(), "out-of-range numeric input rejected");
        assertContains(result.stderr(), "M-code", "numeric input bounds diagnostic");
    }

    static int[] platformConstantOpcodes() {
        return new int[] { 0x0275, 0x0276, 0x0277, 0x0278, 0x0279,
                0x0280, 0x0281, 0x0282, 0x0285, 0x0286, 0x0287, 0x029a, 0x02a2, 0x02ac,
                0x02d0, 0x02d1, 0x02d2, 0x02d3, 0x02d4, 0x02d5,
                0x02e6, 0x02e7, 0x02e8, 0x02e9, 0x02ea, 0x02eb, 0x02ec, 0x02ed };
    }

    static int platformConstantValue(int opcode) {
        return switch (opcode) {
            case 0x0275 -> 2;
            case 0x0276 -> 28;
            case 0x0277 -> 12;
            case 0x0278 -> 4;
            case 0x0279 -> 38;
            case 0x0280 -> 0;
            case 0x0281 -> 1;
            case 0x0282 -> 2;
            case 0x0285 -> 0xf000;
            case 0x0286 -> 0x8000;
            case 0x0287 -> 0x4000;
            case 0x029a -> 1000;
            case 0x02a2 -> 259;
            case 0x02ac -> 260;
            case 0x02d0 -> 0x10;
            case 0x02d1 -> 0x08;
            case 0x02d2, 0x02e8 -> 0x80;
            case 0x02d3 -> 0x40;
            case 0x02d4 -> 0x20;
            case 0x02d5 -> 0x100;
            case 0x02e6 -> -1;
            case 0x02e7 -> 0;
            case 0x02e9 -> 258;
            case 0x02ea -> 0x80000000;
            case 0x02eb -> 0x80000001;
            case 0x02ec -> 0x80000002;
            case 0x02ed -> 0x80000003;
            default -> throw new IllegalArgumentException("Invalid platform constant: " + opcode);
        };
    }

    static int[] platformConstantFixture(int opcode, int observation) {
        // Compare 259 inside the MCO, not as the Windows STILL_ACTIVE process exit code.
        return concatInstructions(quadLiteral(77, 13), new int[] { opcode },
                observation == 0 ? opcode == 0x02a2
                        ? new int[] { 0x00a2, 259, 0, 0x0114 } : new int[] { 0x0035 }
                        : observation == 1 ? new int[] { 0x00ba } : new int[] { 0x0122 },
                new int[] { 0x0014 });
    }

    private static void testPlatformConstants() throws Exception {
        for (int opcode : platformConstantOpcodes()) {
            for (int observation = 0; observation < 3; observation++) {
                CapturedRun result = runNumericMco(platformConstantFixture(opcode, observation));
                assertEquals("", result.stderr(), "platform constant stderr");
                assertEquals(observation == 0 ? opcode == 0x02a2 ? 1 : platformConstantValue(opcode)
                                : observation == 1 ? 0 : 77,
                        result.exitCode(), "platform constant quad and lower value");
            }
        }
    }

    static int[] floatingRemainderFixture(int variant, int observation) {
        double[][] inputs = { { 5.5, 2, 1.5 }, { -5.5, 2, -1.5 }, { 5.5, -2, 1.5 },
                { -4, 2, -0.0 }, { 0, 3, 0 }, { Double.MIN_VALUE, 1, Double.MIN_VALUE },
                { Double.MAX_VALUE, 2, 0 }, { 3, Double.POSITIVE_INFINITY, Double.NaN },
                { Double.POSITIVE_INFINITY, 2, Double.NaN }, { 3, 0, Double.NaN },
                { Double.NaN, 2, Double.NaN }, { 2, Double.NaN, Double.NaN },
                { 3, Double.NEGATIVE_INFINITY, Double.NaN } };
        double[] input = inputs[variant];
        if (observation == 0) {
            return floatingMathFixture(0x02ef, input[0], input[1], input[2]);
        }
        return concatInstructions(floatingLiteral(input[0]), floatingLiteral(input[1]),
                new int[] { 0x02ef, 0x00be },
                ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN ? new int[] { 0x0122 } : new int[] { 0x0123 },
                new int[] { 0x0014 });
    }

    private static void testFloatingRemainder() throws Exception {
        for (int variant = 0; variant < 13; variant++) {
            CapturedRun result = runNumericMco(floatingRemainderFixture(variant, 0));
            assertEquals("", result.stderr(), "floating remainder stderr");
            assertEquals(78, result.exitCode(), "floating remainder value and lower value");
        }
        CapturedRun zero = runNumericMco(floatingRemainderFixture(3, 1));
        assertEquals("", zero.stderr(), "floating remainder signed zero stderr");
        assertEquals(0x80000000, zero.exitCode(), "floating remainder keeps dividend zero sign");
        CapturedRun infiniteDivisor = runNumericMco(floatingRemainderFixture(7, 1));
        assertEquals("", infiniteDivisor.stderr(), "floating remainder infinite divisor stderr");
        assertEquals(0xfff80000, infiniteDivisor.exitCode(), "legacy fmod indefinite NaN bits");
    }

    static int[] reservedEntryFixture(int opcode, int observation) {
        int[] observe = observation == 0 ? new int[] { 0x0035 }
                : observation == 1 ? new int[] { 0x00ba }
                : observation == 2 ? new int[] { 0x0122, 0x0045 }
                : observation == 3 ? new int[] { 0x0122, 0x0053, 0 }
                : new int[] { 0x0122 };
        return concatInstructions(new int[] { 0x00a0, 77, 0x00a0, 55, 0x0063, 3, 0,
                        0x0036, 3, 0, 0x001a, 0x00a0, 33, 0x006b, 0 },
                quadLiteral(123, -1), new int[] { opcode }, observe, new int[] { 0x0014 });
    }

    private static void testReservedEntries() throws Exception {
        int[] expected = { 123, -1, 55, 33, 77 };
        for (int opcode = 0x02f0; opcode <= 0x02f6; opcode++) {
            for (int observation = 0; observation < expected.length; observation++) {
                CapturedRun result = runNumericMco(reservedEntryFixture(opcode, observation));
                assertEquals("", result.stderr(), "reserved entry stderr");
                assertEquals("", result.stdout(), "reserved entry stdout");
                assertEquals(expected[observation], result.exitCode(), "reserved entry preserves state");
            }
        }
    }

    static int utcExpected(int variant, int observation) {
        int[][] fields = {
                { 0, 0, 0, 4, 1, 1, 1970 },
                { 56, 34, 12, 2, 29, 2, 2000 },
                { 7, 14, 3, 2, 19, 1, 2038 },
                { 59, 59, 23, 4, 31, 12, 2020 },
                { 0, 0, 0, 5, 2, 1, 1970 },
                { 30, 31, 23, 5, 13, 2, 2009 },
                { 0, 0, 0, 0, 4, 1, 1970 }
        };
        return observation < 7 ? fields[variant][observation]
                : observation == 7 ? 0 : observation == 8 ? 77 : observation == 9 ? 55 : 13;
    }

    static int[] utcFixture(int variant, int observation) {
        int[] seconds = { 0, 951827696, Integer.MAX_VALUE, 1609459199, 86400, 1234567890, 259200 };
        int[] code = concatInstructions(quadLiteral(77, 13),
                new int[] { 0x00a0, 55, 0x0063, 3, 0, 0x0036, 3, 0 },
                quadLiteral(seconds[variant], -1), new int[] { 0x0290 });
        for (int i = 0; i < (observation < 7 ? observation : observation == 7 ? 0 : 7); i++) {
            code = concatInstructions(code, new int[] { 0x0122 });
        }
        return concatInstructions(code, observation == 7 || observation == 10 ? new int[] { 0x00ba }
                        : observation == 9 ? new int[] { 0x0045 } : new int[0],
                new int[] { 0x0014 });
    }

    private static void testUtcTime() throws Exception {
        for (int variant = 0; variant < 7; variant++) {
            for (int observation = 0; observation < 11; observation++) {
                CapturedRun result = runNumericMco(utcFixture(variant, observation));
                assertEquals("", result.stderr(), "GMT32 stderr");
                assertEquals(utcExpected(variant, observation), result.exitCode(), "GMT32 field and stack");
            }
        }
        CapturedRun invalid = runNumericMco(0x00a1, 0xffff, 0x0290, 0x0017);
        assertEquals(1, invalid.exitCode(), "negative GMT32 rejected");
        assertContains(invalid.stderr(), "GMT32", "GMT32 range diagnostic");
    }

    static int[] runtimeFixture(int variant) {
        int[][] operations = {
                { 0x02a0, 0x0120 },
                { 0x02a0, 0x02a0, 0x0114 },
                { 0x02a0, 0x00ba },
                { 0x02a0, 0x0122 },
                { 0x00a0, 0, 0x029c },
                { 0x00a0, 10, 0x029c },
                { 0x00a0, 0, 0x029c, 0x0045 }
        };
        return concatInstructions(new int[] { 0x00a0, 55, 0x0063, 3, 0, 0x0036, 3, 0 },
                quadLiteral(77, 13), operations[variant], new int[] { 0x0014 });
    }

    static int runtimeExpected(int variant) {
        return variant < 2 ? 1 : variant == 2 ? 0 : variant == 6 ? 55 : 77;
    }

    private static void testRuntimeOperations() throws Exception {
        for (int variant = 0; variant < 7; variant++) {
            long start = System.nanoTime();
            CapturedRun result = runNumericMco(runtimeFixture(variant));
            long elapsed = System.nanoTime() - start;
            assertEquals("", result.stderr(), "runtime operation stderr");
            assertEquals(runtimeExpected(variant), result.exitCode(), "runtime operation stack/result");
            if (variant == 5) {
                assertEquals(true, elapsed >= TimeUnit.MILLISECONDS.toNanos(10),
                        "sleep waits at least ten milliseconds");
            }
        }
        for (int milliseconds : new int[] { 0, -1 }) {
            int[] interruptedSleep = concatInstructions(quadLiteral(milliseconds, -1),
                    new int[] { 0x029c, 0x0017 });
            try (TempMco fixture = new TempMco(createMcoWithLoc(
                    ByteOrder.nativeOrder(), 0x70, interruptedSleep, 64))) {
                Thread.currentThread().interrupt();
                try {
                    CapturedBytes result = runDispatcherBytes(fixture.path().toString());
                    assertEquals(1, result.exitCode(), "interrupted sleep fails");
                    assertContains(new String(result.stderr(), StandardCharsets.UTF_8),
                            "sleep interrupted", "interrupted sleep diagnostic");
                    assertEquals(true, Thread.currentThread().isInterrupted(), "sleep preserves interrupt status");
                } finally {
                    Thread.interrupted();
                }
            }
        }
    }

    static int socketSetExpected(int variant, int observation) {
        int[] results = { 0, 1, 3, 64, 64, 1, 0, 1, 0 };
        if (observation == 0) return results[variant];
        if (observation == 1) return variant == 3 || variant == 4 || variant == 7 ? 0 : 17;
        if (observation == 2) return variant == 3 || variant == 7 ? -1 : 0x12345678;
        return observation == 3 ? 55 : 77;
    }

    static int[] socketSetFixture(int variant, int observation) {
        int[] values = new int[67];
        Arrays.fill(values, 0x12345678);
        values[0] = variant == 0 ? 3 : variant == 1 || variant == 8 ? 0
                : variant == 3 ? 63 : variant == 4 || variant == 7 ? 64 : 2;
        values[1] = 17;
        values[2] = 23;
        if (variant == 3 || variant == 4 || variant == 7) {
            for (int i = 0; i < 64; i++) values[i + 1] = i;
            if (variant == 7) values[64] = -1;
        }
        boolean query = variant >= 5;
        int[] code = concatInstructions(new int[] { 0x00a0, 55, 0x0063, 3, 0, 0x0036, 3, 0 },
                quadLiteral(77, 13),
                variant == 0 ? new int[0] : quadLiteral(variant == 3 || variant == 7 ? -1
                        : variant == 4 ? 99 : variant == 6 ? 19 : 17, -1),
                new int[] { 0x0039, 0x1000, 0, 0, 0, variant == 0 ? 0x02ad : query ? 0x02af : 0x02ae });
        if (observation != 0 && query) code = concatInstructions(code, new int[] { 0x0122 });
        if (observation < 3 && !(observation == 0 && query)) {
            code = concatInstructions(code, new int[] { 0x0037,
                    0x1000 + (observation == 0 ? 0 : observation == 1 ? 4 : variant == 4 ? 260 : 256),
                    0, 0x0047 });
        } else if (observation == 3) {
            code = concatInstructions(code, new int[] { 0x0045 });
        }
        return instructionsWithIntTable(concatInstructions(code, new int[] { 0x0014 }), 0x1000, values);
    }

    private static void testSocketSets() throws Exception {
        for (int variant = 0; variant < 9; variant++) {
            for (int observation = 0; observation < 5; observation++) {
                CapturedRun result = runNumericMco(socketSetFixture(variant, observation));
                assertEquals("", result.stderr(), "fd_set stderr");
                assertEquals(socketSetExpected(variant, observation), result.exitCode(),
                        "fd_set memory/stack " + variant + "/" + observation);
            }
        }
        CapturedRun shortSet = runNumericMco(0x0038, 15, 0, 0, 0, 0x02ad, 0x0017);
        assertEquals(1, shortSet.exitCode(), "truncated fd_set rejected");
        assertContains(shortSet.stderr(), "exceeds", "fd_set bounds diagnostic");
        int[] malformed = instructionsWithIntTable(new int[] {
                0x00a0, 17, 0x0039, 0x1000, 0, 0, 0, 0x02af, 0x0017 }, 0x1000, 65);
        CapturedRun invalidCount = runNumericMco(malformed);
        assertEquals(1, invalidCount.exitCode(), "oversized fd_set query rejected");
        assertContains(invalidCount.stderr(), "fd_set count", "fd_set count diagnostic");
    }

    static int[] floatingBinaryFixture(int opcode, double left, double right, double expected) {
        return concatInstructions(floatingLiteral(left), floatingLiteral(right), new int[] { opcode },
                opcode <= 0x0147 ? concatInstructions(floatingLiteral(expected), new int[] { 0x0148 })
                        : new int[0],
                new int[] { 0x0014 });
    }

    static int[] floatingMathFixture(int opcode, double left, double right, double expected) {
        return concatInstructions(new int[] { 0x00a0, 77 }, floatingLiteral(left),
                opcode == 0x015a || opcode == 0x02ef ? floatingLiteral(right) : new int[0], new int[] { opcode },
                Double.isNaN(expected) ? new int[] { 0x011c, 0x014d }
                        : concatInstructions(floatingLiteral(expected), new int[] { 0x0148 }),
                new int[] { 0x0107, 0x0014 });
    }

    private static void testFloatingMath() throws Exception {
        for (double[] test : new double[][] {
                { 0x014e, 1, 0, 0 }, { 0x014f, 0, 0, 0 }, { 0x0150, 0, 0, 0 },
                { 0x0151, 0, 0, 1 }, { 0x0152, 0, 0, 0 }, { 0x0153, 0, 0, 0 },
                { 0x0154, 0, 0, 1 }, { 0x0155, 0, 0, 0 }, { 0x0156, 0, 0, 0 },
                { 0x0157, 0, 0, 1 }, { 0x0158, 1, 0, 0 }, { 0x0159, 100, 0, 2 },
                { 0x015a, 2, 3, 8 }, { 0x015b, 6.25, 0, 2.5 }, { 0x015c, -3.75, 0, 3.75 },
                { 0x015d, 180, 0, Math.PI }, { 0x015e, Math.PI, 0, 180 },
                { 0x014e, 2, 0, Double.NaN }, { 0x015b, -1, 0, Double.NaN },
                { 0x0158, -1, 0, Double.NaN }, { 0x0158, 0, 0, Double.NEGATIVE_INFINITY },
                { 0x0157, 1000, 0, Double.POSITIVE_INFINITY },
                { 0x015a, -2, 0.5, Double.NaN }, { 0x0156, Double.POSITIVE_INFINITY, 0, 1 },
                { 0x015a, 1, Double.POSITIVE_INFINITY, 1 },
                { 0x015a, 1, Double.NEGATIVE_INFINITY, 1 },
                { 0x015a, -1, Double.POSITIVE_INFINITY, 1 },
                { 0x015a, -1, Double.NEGATIVE_INFINITY, 1 },
                { 0x015a, 1, Double.NaN, Double.NaN },
                { 0x0152, Double.POSITIVE_INFINITY, 0, Double.NaN },
                { 0x015c, Double.NaN, 0, Double.NaN }
        }) {
            CapturedRun result = runNumericMco(floatingMathFixture((int) test[0], test[1], test[2], test[3]));
            assertEquals("", result.stderr(), "floating math stderr");
            assertEquals(78, result.exitCode(), "floating math result and lower stack " + (int) test[0]);
        }
        for (int opcode : new int[] { 0x014f, 0x0150, 0x0152, 0x0153, 0x0155, 0x0156, 0x015b, 0x015c }) {
            int sign = opcode == 0x015c ? 0 : 0x80000000;
            CapturedRun zero = runNumericMco(concatInstructions(floatingLiteral(-0.0),
                    new int[] { opcode, 0x00be },
                    ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN ? new int[] { 0x0122 } : new int[] { 0x0123 },
                    new int[] { 0x00a2 }, mcodeIntWords(sign), new int[] { 0x0114, 0x0014 }));
            assertEquals(1, zero.exitCode(), "floating math signed zero");
            assertEquals("", zero.stderr(), "floating math signed zero stderr");
        }
    }

    private static void testFloatingArithmetic() throws Exception {
        for (double[] test : new double[][] {
                { 0x0144, 1.5, 2.25, 3.75 }, { 0x0145, 1.5, 2.25, -0.75 },
                { 0x0146, -1.5, 2.5, -3.75 }, { 0x0147, -7.0, 2.0, -3.5 },
                { 0x0147, 1.0, 0.0, Double.POSITIVE_INFINITY },
                { 0x0146, Double.MAX_VALUE, 2.0, Double.POSITIVE_INFINITY },
                { 0x0147, Double.MIN_VALUE, 2.0, 0.0 }
        }) {
            CapturedRun result = runSyntheticMco(0x70,
                    floatingBinaryFixture((int) test[0], test[1], test[2], test[3]));
            assertEquals(1, result.exitCode(), "floating arithmetic " + (int) test[0]);
            assertEquals("", result.stderr(), "floating arithmetic stderr");
        }
        for (int opcode = 0x0148; opcode <= 0x014d; opcode++) {
            for (double[] pair : new double[][] { { -1.5, 2.25 }, { 2.25, -1.5 },
                    { 1.5, 1.5 }, { -0.0, 0.0 }, { Double.NaN, 1 }, { 1, Double.NaN } }) {
                double left = pair[0];
                double right = pair[1];
                boolean expected = switch (opcode) {
                    case 0x0148 -> left == right;
                    case 0x0149 -> left > right;
                    case 0x014a -> left < right;
                    case 0x014b -> left >= right;
                    case 0x014c -> left <= right;
                    default -> left != right;
                };
                CapturedRun result = runSyntheticMco(0x70, floatingBinaryFixture(opcode, left, right, 0));
                assertEquals(expected ? 1 : 0, result.exitCode(), "floating comparison " + opcode);
                assertEquals("", result.stderr(), "floating comparison stderr");
            }
        }
        CapturedRun negativeZero = runSyntheticMco(0x70, concatInstructions(
                floatingLiteral(0.0), floatingLiteral(-1.0), new int[] { 0x0146, 0x00be },
                ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN ? new int[] { 0x0122 } : new int[] { 0x0123 },
                new int[] { 0x00a2 }, mcodeIntWords(0x80000000), new int[] { 0x0114, 0x0014 }));
        assertEquals(1, negativeZero.exitCode(), "floating multiplication retains negative zero bit");
        assertEquals("", negativeZero.stderr(), "negative zero stderr");
    }

    static int[] floatingConversionFixture(int opcode, double value) {
        if (opcode == 0x0142) {
            return concatInstructions(new int[] { 0x00a2 }, mcodeIntWords((int) value),
                    new int[] { opcode }, floatingLiteral(value), new int[] { 0x0148, 0x0014 });
        }
        return concatInstructions(floatingLiteral(value), new int[] { opcode, 0x00a2 },
                mcodeIntWords((int) value), new int[] { 0x0114, 0x0014 });
    }

    private static void testFloatingConversions() throws Exception {
        for (int value : new int[] { 0, -1, Integer.MIN_VALUE, Integer.MAX_VALUE }) {
            CapturedRun result = runSyntheticMco(0x70, floatingConversionFixture(0x0142, value));
            assertEquals(1, result.exitCode(), "integer to floating " + value);
            assertEquals("", result.stderr(), "integer to floating stderr");
        }
        for (double value : new double[] { 0.0, -0.0, 3.75, -3.75,
                2147483647.9, -2147483648.9 }) {
            CapturedRun result = runSyntheticMco(0x70, floatingConversionFixture(0x0143, value));
            assertEquals(1, result.exitCode(), "floating to integer " + value);
            assertEquals("", result.stderr(), "floating to integer stderr");
        }
        for (double value : new double[] { Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY,
                2147483648.0, -2147483649.0 }) {
            CapturedRun invalid = runSyntheticMco(0x70, concatInstructions(
                    floatingLiteral(value), new int[] { 0x0143, 0x0014 }));
            assertEquals(1, invalid.exitCode(), "undefined floating cast rejected");
            assertContains(invalid.stderr(), "outside signed 32-bit integer range", "floating cast diagnostic");
        }
        CapturedRun division = runSyntheticMco(0x70, concatInstructions(
                new int[] { 0x00a1, 0xfff9, 0x00a0, 2, 0x0141 }, floatingLiteral(-3.5),
                new int[] { 0x0148, 0x0014 }));
        assertEquals(1, division.exitCode(), "integer division to floating");
        assertEquals("", division.stderr(), "integer division to floating stderr");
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

    static int[] stringMetadataFixture(int opcode, int variant) {
        int[] setup = { 0x00a0, 77, 0x001a,
                0x00a0, 2, 0x0065, 0, 0, 0x00a0, 1, 0x0065, 4, 0,
                0x0038, 0, 0, 5, 0, 0x006d, 0, 0x003a };
        int[] body;
        if (opcode == 0x015f || opcode == 0x0160) {
            body = new int[] { 0x0038, 0, 0, variant == 0 ? 0 : 3, 0, opcode };
        } else if (opcode == 0x0168 || opcode == 0x0169) {
            body = new int[] { 0x0038, 0, 0, 5, 0, opcode, 0x004e, variant * 4, 0 };
        } else if (opcode == 0x016f) {
            body = new int[] { 0x00a0, 11, 0x0063, 2, 0, 0x00a0, 44, 0x0063, 5, 0,
                    0x0038, 3, 0, 2, 0, opcode, 0x004c, variant + 2, 0 };
        } else if (opcode == 0x0170 || opcode == 0x0171) {
            body = new int[] { 0x00a0, variant == 0 ? 0 : 5, 0x0038, 0, 0, 5, 0,
                    opcode, 0x00be };
        } else if (opcode == 0x0172) {
            body = variant == 0 ? new int[] { 0x0038, 0, 0, 5, 0, opcode, 0x00be }
                    : new int[] { 0x0038, 0, 0, 5, 0, opcode, 0x00be, 0x0122,
                            0x0038, 0, 0, 5, 0, 0x00be, 0x0122, 0x0114 };
        } else {
            body = concatInstructions(opcode == 0x0175 ? new int[] { 0x0036, 0, 0, opcode, 0xffff, 0xffff }
                    : new int[] { opcode }, variant == 0 ? new int[0]
                            : variant == 1 ? new int[] { 0x0122, 0x0045 } : new int[] { 0x0122 });
        }
        return concatInstructions(setup, body, new int[] { 0x0014 });
    }

    private static void testStringMetadata() throws Exception {
        for (int opcode : new int[] { 0x015f, 0x0160, 0x0168, 0x0169, 0x0170, 0x0171, 0x0172 }) {
            for (int variant = 0; variant < 2; variant++) {
                int expected = opcode == 0x015f ? (variant == 0 ? 1 : 0)
                        : opcode == 0x0160 ? variant
                        : opcode == 0x0170 || opcode == 0x0171 ? (variant == 0 ? 5 : 0)
                        : opcode == 0x0172 ? (variant == 0 ? 5 : 1) : 0;
                CapturedRun result = runNumericMco(stringMetadataFixture(opcode, variant));
                assertEquals("", result.stderr(), "string metadata stderr");
                assertEquals(expected, result.exitCode(), "string metadata " + opcode + "/" + variant);
            }
        }
        for (int variant = 0; variant < 4; variant++) {
            CapturedRun cleared = runNumericMco(stringMetadataFixture(0x016f, variant));
            assertEquals("", cleared.stderr(), "fixed string clear stderr");
            assertEquals(new int[] { 11, 32, 32, 44 }[variant], cleared.exitCode(), "clear neighbors");
        }
        for (int opcode = 0x0174; opcode <= 0x0176; opcode++) {
            for (int variant = 0; variant < 3; variant++) {
                CapturedRun result = runNumericMco(stringMetadataFixture(opcode, variant));
                int expected = variant == 0 ? (opcode == 0x0174 ? 2 : 1)
                        : variant == 1 ? (opcode == 0x0175 ? 2 : 5) : 77;
                assertEquals("", result.stderr(), "capacity query stderr");
                assertEquals(expected, result.exitCode(), "capacity query value/pointer/stack");
            }
        }
        CapturedRun invalid = runNumericMco(0x0038, 15, 0, 2, 0, 0x016f, 0x0017);
        assertContains(invalid.stderr(), "exceeds the available region", "fixed clear bounds diagnostic");
    }

    private static int[] stringLiteral(byte[] bytes) {
        int[] words = new int[(bytes.length + 1) / 2];
        for (int i = 0; i < bytes.length; i++) {
            int shift = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN ? (i & 1) * 8 : (1 - (i & 1)) * 8;
            words[i / 2] |= Byte.toUnsignedInt(bytes[i]) << shift;
        }
        return concatInstructions(new int[] { (bytes.length & 1) == 0 ? 0x00a5 : 0x00a4, bytes.length }, words);
    }

    static int[] stringStorageFixture(int opcode, int variant, int observation) {
        return stringStorageFixture(opcode, variant, observation, opcode);
    }

    private static int[] stringStorageFixture(int opcode, int variant, int observation, int operation) {
        boolean fixed = opcode >= 0x016b;
        boolean local = opcode == 0x0166 || opcode == 0x016d || variant == 6;
        boolean indirect = opcode == 0x0164 || opcode == 0x016b;
        int capacity = variant == 1 ? 2 : variant == 2 || variant == 3 ? 1 : variant == 4 ? 0 : 4;
        byte[] content = variant == 2 ? new byte[] { (byte) 0x82, (byte) 0xa0 }
                : variant == 3 ? new byte[] { (byte) 0x82, (byte) 0xa0, 'A' } : new byte[] { 'A', 'B', 'C' };
        int[] setup = { 0x00a0, 77, 0x001c, 0x00a0, 127, 0x0038, 0, 0, 16, 0,
                0x00a0, 16, 0x013e, 0x00a0, 127, 0x0043, 0, 16, 0x00a0, 16, 0x013e };
        int[] selected = indirect ? (local ? new int[] { 0x003a } : new int[] { 0x0036, 0, 0 })
                : new int[] { 0x0036, 15, 0 };
        int[] input = stringLiteral(content);
        if (variant == 5) {
            int start = fixed ? 1 : 8;
            int[] initialized = new int[0];
            for (int i = 0; i < content.length; i++) {
                initialized = concatInstructions(initialized, new int[] { 0x00a0, content[i] },
                        local ? new int[] { 0x0069, start + i } : new int[] { 0x0063, start + i, 0 });
            }
            input = concatInstructions(initialized, local ? new int[] { 0x0043, start, content.length }
                    : new int[] { 0x0038, start, 0, content.length, 0 });
        }
        int[] store = indirect ? new int[] { operation, capacity, 0 }
                : opcode == 0x0167 ? new int[] { 0x0038, 0, 0, capacity, 0, operation }
                : local ? new int[] { operation, 0, capacity } : new int[] { operation, 0, 0, capacity, 0 };
        int[] result;
        if (observation == 6) {
            result = new int[] { 0x0045 };
        } else if (observation == 7) {
            result = new int[0];
        } else {
            int offset = observation == 0 ? 0
                    : observation == 4 ? (fixed ? 3 : 4)
                    : observation == 5 ? (fixed ? 4 : 12) : (fixed ? 0 : 8) + observation - 1;
            boolean word = !fixed && (observation == 0 || observation == 4);
            result = local ? new int[] { word ? 0x0055 : 0x0053, offset }
                    : new int[] { word ? 0x004e : 0x004c, offset, 0 };
        }
        return concatInstructions(setup, selected, input, store, result, new int[] { 0x0014 });
    }

    private static int stringStorageExpected(int opcode, int variant, int observation) {
        boolean fixed = opcode >= 0x016b;
        int fitted = variant == 1 ? 2 : variant == 2 || variant == 4 ? 0 : variant == 3 ? 1 : 3;
        int capacity = variant == 1 ? 2 : variant == 2 || variant == 3 ? 1 : variant == 4 ? 0 : 4;
        if (observation == 7) {
            return 77;
        }
        if (observation == 6) {
            if (opcode != 0x0164 && opcode != 0x016b) {
                return 127;
            }
            return fixed ? 'A' : ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN ? fitted : 0;
        }
        if (!fixed && observation == 0) {
            return fitted;
        }
        if (!fixed && observation == 4) {
            return 0;
        }
        if (observation == 5) {
            return 127;
        }
        int index = observation == 0 ? 0 : observation == 4 ? 3 : observation - 1;
        return index < fitted ? (variant == 3 ? 0x82 : 'A' + index)
                : fixed && index < capacity ? ' ' : 127;
    }

    private static void testStringStorage() throws Exception {
        for (int opcode : new int[] { 0x0164, 0x0165, 0x0166, 0x0167, 0x016b, 0x016c, 0x016d }) {
            for (int variant = 0; variant < 6; variant++) {
                for (int observation : new int[] { 0, 1, 2 }) {
                    CapturedRun result = runNumericMco(stringStorageFixture(opcode, variant, observation));
                    assertEquals("", result.stderr(), "string storage stderr");
                    assertEquals(stringStorageExpected(opcode, variant, observation), result.exitCode(),
                            "string storage " + opcode + "/" + variant + "/" + observation);
                }
            }
            for (int observation : new int[] { 4, 5, 6, 7 }) {
                CapturedRun result = runNumericMco(stringStorageFixture(opcode, 0, observation));
                assertEquals("", result.stderr(), "string storage metadata stderr");
                assertEquals(stringStorageExpected(opcode, 0, observation), result.exitCode(),
                        "storage metadata/pointer/stack");
            }
        }
        for (int opcode : new int[] { 0x0164, 0x016b }) {
            CapturedRun local = runNumericMco(stringStorageFixture(opcode, 6, 1));
            assertEquals("", local.stderr(), "indirect local storage stderr");
            assertEquals(65, local.exitCode(), "indirect local storage");
        }
        CapturedRun badCapacity = runNumericMco(0x00a5, 0, 0x0165, 0, 0, 0xffff, 0xffff, 0x0017);
        assertContains(badCapacity.stderr(), "String capacity exceeds supported range", "storage capacity guard");
        CapturedRun badTarget = runNumericMco(0x00a5, 2, 0x4241, 0x016c, 15, 0, 2, 0, 0x0017);
        assertContains(badTarget.stderr(), "exceeds the available region", "storage target bounds");
    }

    static int[] stringLimitFixture(int opcode, int variant, int observation) {
        byte[] bytes = switch (variant) {
            case 1 -> new byte[] { (byte) 0x82, (byte) 0xa0, 'A' };
            case 2 -> new byte[] { 'A', (byte) 0x82, (byte) 0xa0 };
            case 3 -> new byte[] { (byte) 0x82 };
            case 4 -> new byte[0];
            default -> new byte[] { 'A', 'B', 'C' };
        };
        int limit = variant == 1 ? 1 : variant == 3 || variant == 4 ? 0 : variant == 5 ? -1 : 2;
        int[] observe = observation == 0 ? new int[0]
                : observation == 1 ? new int[] { 0x0122, 0x00be }
                : observation == 2 ? new int[] { 0x0122, 0x008f, 0x00be, 0x0122 }
                : new int[] { 0x0122, 0x0122 };
        return concatInstructions(new int[] { 0x00a0, 77 }, stringLiteral(bytes),
                new int[] { 0x00a2 }, mcodeIntWords(limit), new int[] { opcode }, observe, new int[] { 0x0014 });
    }

    private static void testStringLimits() throws Exception {
        for (int opcode : new int[] { 0x0162, 0x0163 }) {
            for (int variant = 0; variant < 6; variant++) {
                int length = variant == 0 ? 2 : variant == 1 ? 1 : variant == 2 ? (opcode == 0x0162 ? 2 : 1)
                        : variant == 5 ? 3 : 0;
                for (int observation : new int[] { 0, 1, 3 }) {
                    CapturedRun result = runNumericMco(stringLimitFixture(opcode, variant, observation));
                    assertEquals("", result.stderr(), "string limit stderr");
                    assertEquals(observation == 0 ? (variant < 4 ? 1 : 0)
                            : observation == 1 ? length : 77, result.exitCode(), "limit result/length/stack");
                }
                if (length != 0) {
                    CapturedRun first = runNumericMco(stringLimitFixture(opcode, variant, 2));
                    int expected = opcode == 0x0163 ? (variant == 1 ? 0x82 : 'A')
                            : variant == 0 ? 'B' : variant == 2 ? 0x82 : 'A';
                    assertEquals("", first.stderr(), "limited content stderr");
                    assertEquals(expected, first.exitCode(), "limited content first byte");
                }
            }
        }
    }

    private static boolean stringEditIndirect(int opcode) {
        return opcode == 0x0178 || opcode == 0x017a || opcode == 0x017c || opcode == 0x017e
                || opcode >= 0x0180 && (opcode & 1) == 0;
    }

    static int[] stringEditFixture(int opcode, int variant, int observation) {
        return stringEditFixture(opcode, variant, observation, opcode);
    }

    private static int[] stringEditFixture(int opcode, int variant, int observation, int actualOpcode) {
        int capacity = variant == 2 ? 4 : variant == 3 ? 2 : 6;
        int margin = variant == 2 ? 1 : variant == 3 ? 0 : 2;
        byte[] content = opcode >= 0x018d
                ? variant == 1 ? new byte[] { 'a', (byte) 0x82, (byte) 0x81, 'z' }
                        : variant == 2 ? new byte[] { (byte) 0x82 }
                                : variant == 3 ? new byte[0] : new byte[] { 'a', 'b' }
                : new byte[] { 'a', 'b' };
        int[] setup = { 0x00a0, 77, 0x001a, 0x00a0, 127, 0x0038, 0, 0, 16, 0,
                0x00a0, 16, 0x013e, 0x00a0, content.length, 0x0065, 0, 0,
                0x00a0, margin, 0x0065, 4, 0 };
        for (int i = 0; i < content.length; i++) {
            setup = concatInstructions(setup, new int[] { 0x00a0, Byte.toUnsignedInt(content[i]),
                    0x0063, 8 + margin + i, 0 });
        }
        setup = concatInstructions(setup, new int[] { 0x0038, 0, 0, capacity, 0, 0x006d, 0 },
                stringEditIndirect(opcode) ? new int[] { 0x003a } : new int[] { 0x0036, 0, 0 });
        int[] argument = opcode <= 0x017a ? quadLiteral(variant == 0 ? 'Z' : 0x182a0, 123)
                : opcode <= 0x017e ? stringLiteral(variant == 0 ? new byte[] { 'X', 'Y', 'Z' }
                        : new byte[] { (byte) 0x82, (byte) 0xa0, 'X' })
                : opcode == 0x0183 || opcode == 0x0184 || opcode == 0x0187 || opcode == 0x0188
                        ? quadLiteral(variant == 1 ? 0 : variant == 2 ? -1 : 1, 123)
                : opcode >= 0x0189 && opcode <= 0x018c
                        ? quadLiteral(variant == 0 ? 1 : variant == 1 ? 0 : variant == 2 ? -1 : 2, 123)
                        : new int[0];
        int[] operation = stringEditIndirect(opcode) ? new int[] { actualOpcode }
                : concatInstructions(new int[] { actualOpcode }, mcodeIntWords(capacity));
        int[] result = observation == 0 ? new int[] { 0x004e, 0, 0 }
                : observation == 1 ? new int[] { 0x004e, 4, 0 }
                : observation == 2 ? new int[] { 0x0038, 0, 0, capacity, 0, 0x016a,
                        0x008f, 0x00be, 0x0122 }
                : observation == 4 ? new int[] { 0x004c, 14, 0 }
                : observation == 5 ? new int[] { 0x0045 }
                : observation >= 8 ? new int[] { 0x004c, observation, 0 } : new int[0];
        return concatInstructions(setup, argument, operation, result, new int[] { 0x0014 });
    }

    private static int[] stringEditExpected(int opcode, int variant) {
        int margin = variant == 2 ? 1 : variant == 3 ? 0 : 2;
        if (opcode <= 0x0178) {
            return new int[] { variant == 0 ? 3 : variant == 1 ? 4 : 2, margin, 'a' };
        }
        if (opcode <= 0x017a) {
            return new int[] { variant == 0 ? 3 : variant == 1 ? 4 : 2,
                    variant == 0 ? 1 : variant == 1 ? 0 : margin, variant == 0 ? 'Z' : variant == 1 ? 0x82 : 'a' };
        }
        if (opcode <= 0x017c) {
            return new int[] { variant <= 1 ? 4 : variant == 2 ? 3 : 2, margin, 'a' };
        }
        if (opcode <= 0x017e) {
            return new int[] { variant == 0 ? 4 : variant == 3 ? 2 : 3,
                    variant == 1 ? 1 : 0, variant == 0 ? 'Y' : variant == 3 ? 'a' : 'X' };
        }
        if (opcode <= 0x0180) {
            return new int[] { variant == 2 ? 4 : variant == 3 ? 2 : 6, 0, variant == 3 ? 'a' : ' ' };
        }
        if (opcode <= 0x0184) {
            return new int[] { 2, variant == 3 ? 0 : variant == 2 ? 2
                    : opcode <= 0x0182 ? 4 : variant == 1 ? 2 : 3, 'a' };
        }
        if (opcode <= 0x0188) {
            return new int[] { 2, opcode <= 0x0186 ? 0 : variant == 0 ? 1 : variant == 1 ? 2 : 0, 'a' };
        }
        int value = variant == 0 ? 1 : variant == 1 ? 0 : variant == 2 ? -1 : 2;
        if (opcode <= 0x018a) {
            return new int[] { value, margin, 'a' };
        }
        if (opcode <= 0x018c) {
            return new int[] { 2, value, variant == 2 ? 'a' : 127 };
        }
        return new int[] { variant == 1 ? 4 : variant == 2 ? 1 : variant == 3 ? 0 : 2,
                margin, variant <= 1 ? 'A' : variant == 2 ? 0x82 : 127 };
    }

    private static void checkStringEdits(int first, int last) throws Exception {
        for (int opcode = first; opcode <= last; opcode++) {
            for (int variant = 0; variant < 4; variant++) {
                int[] expected = stringEditExpected(opcode, variant);
                for (int observation : new int[] { 0, 1, 2, 4, 5, 6 }) {
                    if (observation == 2 && (expected[0] <= 0 || expected[1] < 0)) {
                        continue;
                    }
                    CapturedRun result = runNumericMco(stringEditFixture(opcode, variant, observation));
                    int pointer = stringEditIndirect(opcode) ? (variant == 2 ? 4 : variant == 3 ? 2 : 6) : expected[0];
                    int value = observation < 3 ? expected[observation]
                            : observation == 4 ? 127 : observation == 5
                                    ? (pointer >>> (ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN ? 0 : 24)) & 0xff
                                    : 77;
                    assertEquals("", result.stderr(), "string edit stderr " + opcode + "/" + variant + "/" + observation);
                    assertEquals(value, result.exitCode(), "string edit " + opcode + "/" + variant + "/" + observation);
                }
            }
        }
    }

    private static void testStringEdits() throws Exception {
        checkStringEdits(0x0177, 0x0180);
        for (int[] test : new int[][] {
                { 0x0178, 12, 'Z' }, { 0x0179, 9, 'Z' }, { 0x017c, 12, 'X' },
                { 0x017c, 13, 'Y' }, { 0x017d, 8, 'Y' }, { 0x017d, 9, 'Z' },
                { 0x017f, 8, ' ' }, { 0x0180, 13, ' ' }
        }) {
            CapturedRun result = runNumericMco(stringEditFixture(test[0], 0, test[1]));
            assertEquals("", result.stderr(), "string edit body stderr");
            assertEquals(test[2], result.exitCode(), "edited body bytes");
        }
    }

    private static void testStringLayout() throws Exception {
        checkStringEdits(0x0181, 0x018e);
        for (int opcode : new int[] { 0x018d, 0x018e }) {
            CapturedRun fullwidth = runNumericMco(stringEditFixture(opcode, 1, 12));
            assertEquals("", fullwidth.stderr(), "fullwidth uppercase stderr");
            assertEquals(0x60, fullwidth.exitCode(), "Shift-JIS fullwidth lowercase conversion");
        }
    }

    private static byte[] stringCutContent(int variant) {
        return switch (variant) {
            case 0 -> new byte[] { 'a', 'b', 'c', 'd' };
            case 2 -> new byte[0];
            case 3 -> new byte[] { (byte) 0x82 };
            case 4 -> new byte[] { 'A', (byte) 0x82, (byte) 0xa0 };
            case 7 -> new byte[] { (byte) 0x82, (byte) 0x82, (byte) 0x82, 'A' };
            default -> new byte[] { (byte) 0x82, (byte) 0xa0, 'A', (byte) 0x82, (byte) 0xa2 };
        };
    }

    private static int[] stringVariableSetup(int storage, byte[] content, int capacity) {
        int[] setup = { 0x00a0, 77, 0x001a, 0x00a0, 127, 0x0038, 0, 0, 16, 0,
                0x00a0, 16, 0x013e, 0x00a0, content.length, 0x0065, 0, 0,
                0x00a0, 1, 0x0065, 4, 0 };
        for (int i = 0; i < content.length; i++) {
            setup = concatInstructions(setup, new int[] { 0x00a0, Byte.toUnsignedInt(content[i]),
                    0x0063, 9 + i, 0 });
        }
        setup = concatInstructions(setup, storage == 0 ? new int[] { 0x0036, 0, 0 }
                : concatInstructions(storage == 1 ? new int[] { 0x0038, 9, 0, content.length, 0 }
                        : new int[] { 0x0038, 0, 0, capacity, 0 }, new int[] { 0x006d, 0, 0x003a }));
        return setup;
    }

    static int[] stringCutFixture(int opcode, int variant, int observation) {
        int group = (opcode - 0x018f) / 3;
        int storage = (opcode - 0x018f) % 3;
        boolean multiple = group >= 8;
        boolean extract = group >= 4 && group <= 9 || group >= 12 && group <= 15;
        int[] setup = stringVariableSetup(storage, stringCutContent(variant), 6);
        int requested = variant == 1 ? 1 : variant == 5 ? 0 : variant == 6 ? -1 : 2;
        int[] argument = multiple ? quadLiteral(requested, 123) : new int[0];
        return concatInstructions(setup, argument, new int[] { opcode },
                stringVariableObservation(storage, multiple, extract, observation), new int[] { 0x0014 });
    }

    private static int[] stringVariableObservation(int storage, boolean multiple, boolean extract, int observation) {
        int[] observe;
        if (observation == 2) {
            observe = multiple ? new int[] { 0x00be } : new int[0];
        } else if (observation == 3) {
            observe = multiple ? new int[] { 0x008f, 0x00be, 0x0122 } : new int[] { 0x00ba };
        } else if (observation == 8) {
            observe = new int[] { 0x00be, 0x0122, 0x0038, 9, 0, 0, 0, 0x00be, 0x0122, 0x010a };
        } else {
            observe = observation == 0 ? (storage == 1 ? new int[] { 0x0055, 0 }
                    : new int[] { 0x004e, 0, 0 })
                    : observation == 1 ? (storage == 1
                            ? new int[] { 0x0055, 4, 0x0038, 9, 0, 0, 0, 0x00be, 0x0122,
                                    0x010a, 0x0105, 1 }
                            : new int[] { 0x004e, 4, 0 })
                    : observation == 4 ? new int[] { 0x004c, 9, 0 }
                    : observation == 5 ? new int[] { 0x0045 }
                    : observation == 7 ? new int[] { 0x004c, 14, 0 } : new int[0];
            if (extract) {
                observe = concatInstructions(new int[] { 0x0122 }, observe);
            }
        }
        return observe;
    }

    private static int stringCutCount(int group, int variant) {
        boolean multiple = group >= 8;
        boolean characters = group < 8 ? (group & 1) != 0 : group >= 12;
        if (group == 14 || group == 15) {
            return (group == 14 ? new int[] { 1, 0, 0, 1, 1, 0, 5, 2 }
                    : new int[] { 1, 0, 0, 1, 1, 0, 5, 1 })[variant];
        }
        if (variant == 2 || multiple && variant == 5) {
            return 0;
        }
        if (multiple && variant == 6 || variant == 3) {
            return stringCutContent(variant).length;
        }
        if (!characters) {
            return multiple && variant != 1 ? 2 : 1;
        }
        if (variant == 0) {
            return multiple ? 2 : 1;
        }
        if (variant == 4) {
            return multiple ? 3 : group == 3 || group == 7 ? 2 : 1;
        }
        return multiple && variant == 7 ? 4 : 2;
    }

    private static void checkStringCuts(int first, int last) throws Exception {
        checkStringCuts(first, last, false);
    }

    private static void checkStringCuts(int first, int last, boolean stack) throws Exception {
        for (int opcode = first; opcode <= last; opcode++) {
            int group = (opcode - 0x018f) / 3;
            int storage = (opcode - 0x018f) % 3;
            if (stack && storage != 0) {
                continue;
            }
            boolean split = group == 14 || group == 15;
            boolean right = !split && (group < 8 ? (group & 2) != 0 : (group & 1) != 0);
            boolean multiple = group >= 8;
            boolean extract = group >= 4 && group <= 9 || group >= 12 && group <= 15;
            for (int variant = 0; variant < 8; variant++) {
                byte[] content = stringCutContent(variant);
                int count = stringCutCount(group, variant);
                int removed = split ? (group == 14 ? new int[] { 2, 2, 0, 1, 3, 0, 5, 4 }
                        : new int[] { 2, 1, 0, 1, 2, 0, 5, 2 })[variant] : count;
                int length = content.length - removed;
                int start = right ? length : 0;
                for (int observation : new int[] { 0, 1, 2, 3, 4, 5, 6, 7, 8 }) {
                    if ((observation == 2 || observation == 3 || observation == 8) && !extract
                            || observation == 8 && !multiple
                            || observation == 3 && multiple && count == 0) {
                        continue;
                    }
                    int pointer = stack ? content.length : storage == 2 ? 6 : length;
                    int character = count == 0 ? 0 : Byte.toUnsignedInt(content[start]);
                    if (!multiple && count == 2) {
                        character = (character << 8) | Byte.toUnsignedInt(content[start + 1]);
                    }
                    int expected = observation == 0 ? length : observation == 1 ? 1 + (right ? 0 : removed)
                            : observation == 2 ? (multiple ? count : character)
                            : observation == 3 ? (multiple ? character : 0)
                            : observation == 4 ? (content.length == 0 ? 127 : Byte.toUnsignedInt(content[0]))
                            : observation == 5
                                    ? (pointer >>> (ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN ? 0 : 24)) & 0xff
                            : observation == 6 ? 77 : observation == 7 ? 127 : start;
                    CapturedRun result = runNumericMco(stack ? stackStringCutFixture(opcode, variant, observation)
                            : stringCutFixture(opcode, variant, observation));
                    assertEquals("", result.stderr(), "string cut stderr " + opcode + "/" + variant + "/" + observation);
                    assertEquals(expected, result.exitCode(), "string cut " + opcode + "/" + variant + "/" + observation);
                }
            }
        }
    }

    static int stackStringCutOpcode(int baseOpcode) {
        return 0x01f7 + new int[] { 0, 2, 1, 3, 4, 6, 5, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17 }
                [(baseOpcode - 0x018f) / 3];
    }

    private static int[] stackStringSetup(byte[] content) {
        return concatInstructions(stringVariableSetup(1, content, 7), new int[] { 0x0052, 0, 0 });
    }

    private static int[] stackStringObservation(boolean multiple, boolean extract, int observation) {
        if (observation == 2 || observation == 3 || observation == 8) {
            return stringVariableObservation(1, multiple, extract, observation);
        }
        int[] discardResult = extract ? new int[] { 0x0122 } : new int[0];
        int[] observe = observation == 0 ? new int[] { 0x00be }
                : observation == 1 ? new int[] { 0x00be, 0x0122, 0x0038, 9, 0, 0, 0,
                        0x00be, 0x0122, 0x010a, 0x0105, 1 }
                : concatInstructions(new int[] { 0x0122 }, stringVariableObservation(1, false, false, observation));
        return concatInstructions(discardResult, observe);
    }

    static int[] stackStringCutFixture(int baseOpcode, int variant, int observation) {
        int group = (baseOpcode - 0x018f) / 3;
        boolean multiple = group >= 8;
        boolean extract = group >= 4 && group <= 9 || group >= 12 && group <= 15;
        int requested = variant == 1 ? 1 : variant == 5 ? 0 : variant == 6 ? -1 : 2;
        return concatInstructions(stackStringSetup(stringCutContent(variant)),
                multiple ? quadLiteral(requested, 123) : new int[0],
                new int[] { stackStringCutOpcode(baseOpcode) },
                stackStringObservation(multiple, extract, observation), new int[] { 0x0014 });
    }

    private static void testStringSequenceCuts() throws Exception {
        checkStringCuts(0x01a7, 0x01b8);
        checkStringCuts(0x01bf, 0x01c4);
        CapturedRun badLength = runNumericMco(0x00a2, 0xffff, 0xffff, 0x0065, 0, 0,
                0x0036, 0, 0, 0x018f, 0x0017);
        assertContains(badLength.stderr(), "String capacity exceeds supported range", "cut length guard");
        CapturedRun badMargin = runNumericMco(0x00a0, 1, 0x0065, 0, 0,
                0x00a2, 0xffff, 0xffff, 0x0065, 4, 0, 0x0036, 0, 0, 0x0192, 0x0017);
        assertContains(badMargin.stderr(), "Invalid string instance margin", "cut margin guard");
        CapturedRun badSource = runNumericMco(0x00a0, 17, 0x0065, 0, 0,
                0x0036, 0, 0, 0x0192, 0x0017);
        assertContains(badSource.stderr(), "exceeds the available region", "cut source bounds");
    }

    private static byte[] whitespaceContent(int variant) {
        return switch (variant) {
            case 0 -> new byte[] { ' ', ',', 'a', 'b', ',', ' ' };
            case 1 -> new byte[] { (byte) 0x81, 0x40, 'a', (byte) 0x81, 0x43 };
            case 2 -> new byte[0];
            case 3 -> new byte[] { 0, 0x1f, ',', (byte) 0x81, 0x41 };
            case 4 -> new byte[] { (byte) 0x81, (byte) 0x82, 'a', (byte) 0x82 };
            case 5 -> new byte[] { 'a', ',', 'b' };
            case 6 -> new byte[] { (byte) 0x82, 0x20, 'A' };
            case 7 -> new byte[] { ',', ',', 'A' };
            default -> throw new IllegalArgumentException("Invalid whitespace variant");
        };
    }

    static int[] stringWhitespaceFixture(int opcode, int variant, int observation) {
        int group = (opcode - 0x01c5) / 3;
        int storage = (opcode - 0x01c5) % 3;
        return concatInstructions(stringVariableSetup(storage, whitespaceContent(variant), 7),
                new int[] { opcode }, stringVariableObservation(storage, group == 2, group == 2, observation),
                new int[] { 0x0014 });
    }

    private static void testStringWhitespace() throws Exception {
        int[] left = { 2, 2, 0, 5, 0, 0, 0, 2 };
        int[] right = { 2, 2, 0, 5, 0, 0, 0, 0 };
        int[] word = { 2, 1, 0, 0, 4, 1, 3, 1 };
        for (int opcode = 0x01c5; opcode <= 0x01cd; opcode++) {
            int group = (opcode - 0x01c5) / 3;
            int storage = (opcode - 0x01c5) % 3;
            for (int variant = 0; variant < 8; variant++) {
                byte[] content = whitespaceContent(variant);
                int removed = group == 0 ? left[variant] : group == 1 ? right[variant] : left[variant] + word[variant];
                int length = content.length - removed;
                for (int observation : new int[] { 0, 1, 2, 3, 4, 5, 6, 7, 8 }) {
                    if ((observation == 2 || observation == 3 || observation == 8) && group != 2
                            || observation == 3 && word[variant] == 0) {
                        continue;
                    }
                    int pointer = storage == 2 ? 7 : length;
                    int expected = observation == 0 ? length : observation == 1 ? 1 + (group == 1 ? 0 : removed)
                            : observation == 2 ? word[variant]
                            : observation == 3 ? Byte.toUnsignedInt(content[left[variant]])
                            : observation == 4 ? (content.length == 0 ? 127 : Byte.toUnsignedInt(content[0]))
                            : observation == 5
                                    ? (pointer >>> (ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN ? 0 : 24)) & 0xff
                            : observation == 6 ? 77 : observation == 7
                                    ? (content.length < 6 ? 127 : Byte.toUnsignedInt(content[5])) : left[variant];
                    CapturedRun result = runNumericMco(stringWhitespaceFixture(opcode, variant, observation));
                    assertEquals("", result.stderr(), "whitespace stderr");
                    assertEquals(expected, result.exitCode(), "whitespace " + opcode + "/" + variant + "/" + observation);
                }
            }
        }
    }

    static int[] stringQueryFixture(int opcode, int variant, int observation) {
        boolean slice = opcode >= 0x01d5;
        int requested = variant == 5 ? 0 : variant == 6 ? -1 : 2;
        int[] observe = observation == 0 ? (slice ? new int[] { 0x00be } : new int[0])
                : observation == 1 ? new int[] { 0x0122 }
                : observation == 2 ? new int[] { 0x008f, 0x00be, 0x0122 }
                : observation == 3 ? (slice
                        ? new int[] { 0x00be, 0x0122, 0x0058, 0, 0x00be, 0x0122, 0x010a }
                        : new int[] { 0x00ba })
                : new int[] { 0x0122, 0x0045 };
        return concatInstructions(new int[] { 0x00a0, 77, 0x001a, 0x00a0, 11, 0x0063, 0, 0,
                        0x0036, 0, 0 }, stringLiteral(stringCutContent(variant)),
                new int[] { 0x011c, 0x006d, 0 }, opcode >= 0x01d3 ? quadLiteral(requested, 123) : new int[0],
                new int[] { opcode }, observe, new int[] { 0x0014 });
    }

    private static void testStringQueries() throws Exception {
        checkStringQueries(false);
    }

    private static void checkStringQueries(boolean stack) throws Exception {
        int[][] values = {
                { 4, 3, 0, 1, 2, 3, 3, 2 },
                { 97, 130, 0, 130, 65, 130, 130, 130 },
                { 97, 33440, 0, 130, 65, 33440, 33440, 33410 },
                { 100, 162, 0, 130, 160, 162, 162, 65 },
                { 100, 33442, 0, 130, 33440, 33442, 33442, 33345 },
                { 98, 65, 0, 0, 33440, 0, 0, 33345 },
                { 99, 65, 0, 0, 65, 0, 0, 33410 },
                { 2, 3, 0, 1, 3, 0, 5, 4 },
                { 2, 3, 0, 1, 3, 0, 5, 4 }
        };
        for (int opcode = 0x01ce; opcode <= 0x01d6; opcode++) {
            if (stack && opcode == 0x01ce) {
                continue;
            }
            boolean slice = opcode >= 0x01d5;
            for (int variant = 0; variant < 8; variant++) {
                for (int observation = 0; observation < (stack ? 7 : 5); observation++) {
                    int value = values[opcode - 0x01ce][variant];
                    if (observation == 2 && (!slice || value == 0)) {
                        continue;
                    }
                    int start = opcode == 0x01d6 ? stringCutContent(variant).length - value : 0;
                    int expected = observation == 0 ? value : observation == 1 ? 77
                            : observation == 2 ? Byte.toUnsignedInt(stringCutContent(variant)[start])
                            : observation == 3 ? start : observation == 4 ? (stack ? stringCutContent(variant).length : 11)
                            : observation == 5 ? stringCutContent(variant).length : 0;
                    int stackOpcode = stack ? new int[] { 0x020d, 0x020f, 0x020e, 0x0210,
                            0x0211, 0x0212, 0x0215, 0x0216 }[opcode - 0x01cf] : 0;
                    CapturedRun result = runNumericMco(stack ? stackStringQueryFixture(stackOpcode, variant, observation)
                            : stringQueryFixture(opcode, variant, observation));
                    assertEquals("", result.stderr(), "string query stderr");
                    assertEquals(expected, result.exitCode(), "string query " + opcode + "/" + variant + "/" + observation);
                }
            }
        }
        CapturedRun invalid = runNumericMco(0x0038, 15, 0, 2, 0, 0x01ce, 0x0017);
        assertContains(invalid.stderr(), "exceeds the available region", "character count bounds");
        if (stack) {
            for (int opcode : new int[] { 0x0213, 0x0214 }) {
                for (int[] test : new int[][] { { 1, 0, 1 }, { 1, 2, opcode == 0x0213 ? 130 : 162 },
                        { 1, 3, opcode == 0x0213 ? 0 : 4 }, { 5, 0, 0 }, { 6, 0, 5 }, { 1, 5, 5 } }) {
                    CapturedRun result = runNumericMco(stackStringQueryFixture(opcode, test[0], test[1]));
                    assertEquals("", result.stderr(), "retained byte slice stderr");
                    assertEquals(test[2], result.exitCode(), "retained byte slice");
                }
            }
        }
    }

    static int[] stackStringQueryFixture(int opcode, int variant, int observation) {
        boolean slice = opcode >= 0x0213;
        boolean argument = opcode >= 0x0211;
        int requested = variant == 5 ? 0 : variant == 6 ? -1 : opcode <= 0x0214 && slice ? 1 : 2;
        int[] observe = observation == 0 ? (slice ? new int[] { 0x00be } : new int[0])
                : observation == 1 ? new int[] { 0x0122, 0x0122 }
                : observation == 2 ? new int[] { 0x008f, 0x00be, 0x0122 }
                : observation == 3 ? (slice ? new int[] { 0x00be, 0x0122, 0x0038, 9, 0, 0, 0,
                        0x00be, 0x0122, 0x010a } : new int[] { 0x00ba })
                : observation == 4 ? new int[] { 0x0122, 0x0045 }
                : observation == 5 ? new int[] { 0x0122, 0x00be }
                : new int[] { 0x0122, 0x00be, 0x0122, 0x0038, 9, 0, 0, 0, 0x00be, 0x0122, 0x010a };
        return concatInstructions(stackStringSetup(stringCutContent(variant)),
                argument ? quadLiteral(requested, 123) : new int[0], new int[] { opcode }, observe,
                new int[] { 0x0014 });
    }

    private static byte[] stackWhitespaceContent(int variant) {
        return variant < 8 ? whitespaceContent(variant) : switch (variant) {
            case 8 -> new byte[] { ' ', (byte) 0x81, (byte) 0xa6, 'X' };
            case 9 -> new byte[] { ' ', '[', 'a', ']' };
            case 10 -> new byte[] { 'a', '(', 'b' };
            case 11 -> new byte[] { (byte) 0x81, 0x69, 'A' };
            case 12 -> new byte[] { 'a', (byte) 0x81, (byte) 0xa6, 'b' };
            case 13 -> new byte[] { (byte) 0x82, 0x20, (byte) 0x81, (byte) 0xa6, 'B' };
            default -> throw new IllegalArgumentException("Invalid stack whitespace variant");
        };
    }

    static int[] stackStringWhitespaceFixture(int opcode, int variant, int observation) {
        return concatInstructions(stackStringSetup(stackWhitespaceContent(variant)), new int[] { opcode },
                stackStringObservation(true, opcode >= 0x020b, observation), new int[] { 0x0014 });
    }

    private static void testStackStringWhitespace() throws Exception {
        int[] left = { 2, 2, 0, 5, 0, 0, 0, 2, 4, 1, 0, 0, 0, 0 };
        int[] right = { 2, 2, 0, 5, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0 };
        int[] word = { 2, 1, 0, 0, 4, 1, 3, 1, 0, 3, 3, 3, 4, 5 };
        int[] mind = { 2, 1, 0, 0, 4, 1, 3, 1, 0, 1, 1, 2, 4, 5 };
        for (int opcode = 0x0209; opcode <= 0x020c; opcode++) {
            for (int variant = 0; variant < left.length; variant++) {
                byte[] content = stackWhitespaceContent(variant);
                boolean extract = opcode >= 0x020b;
                boolean separator = opcode == 0x020c && (variant == 9 || variant == 11);
                int count = opcode == 0x020c ? mind[variant] : word[variant];
                int removed = opcode == 0x020a ? right[variant]
                        : left[variant] + (extract && !separator ? count : 0);
                for (int observation : new int[] { 0, 1, 2, 3, 4, 5, 6, 8 }) {
                    if ((observation == 2 || observation == 3 || observation == 8) && !extract
                            || observation == 3 && count == 0) {
                        continue;
                    }
                    int expected = observation == 0 ? content.length - removed
                            : observation == 1 ? 1 + (opcode == 0x020a ? 0 : removed)
                            : observation == 2 ? count : observation == 3 ? Byte.toUnsignedInt(content[left[variant]])
                            : observation == 4 ? (content.length == 0 ? 127 : Byte.toUnsignedInt(content[0]))
                            : observation == 5 ? content.length : observation == 6 ? 77 : left[variant];
                    CapturedRun result = runNumericMco(stackStringWhitespaceFixture(opcode, variant, observation));
                    assertEquals("", result.stderr(), "stack whitespace stderr");
                    assertEquals(expected, result.exitCode(), "stack whitespace " + opcode + "/" + variant + "/" + observation);
                }
            }
        }
    }

    static int[] stackStringSearchFixture(int opcode, int variant, int observation) {
        boolean scalar = opcode == 0x0217;
        byte[] source = variant == 4 ? new byte[0] : variant == 6 ? new byte[] { 'a', 'a', 'a', 'b' }
                : new byte[] { 'a', (byte) 0x82, (byte) 0xa0, 'a', 'b' };
        byte[] key = variant == 1 ? new byte[] { (byte) 0xa0 } : variant == 2 ? new byte[] { 'a' }
                : variant == 3 ? new byte[] { 'z' } : variant == 5 ? new byte[0]
                : variant == 6 ? new byte[] { 'a', 'a', 'b' } : new byte[] { 'a', 'b' };
        int target = variant == 1 ? 0xa0 : variant == 2 ? 'a' : variant == 3 ? 'z'
                : variant == 6 ? 'b' : variant == 7 ? 'a' : 0x182a0;
        int[] rawLength = scalar && variant == 7
                ? concatInstructions(quadLiteral(-1, 123), new int[] { 0x01ec }) : new int[0];
        int[] observe = observation == 0 ? new int[0] : observation == 1 ? new int[] { 0x0122, 0x00be }
                : observation == 2 ? new int[] { 0x0122, 0x00be, 0x0122, 0x0038, 9, 0, 0, 0, 0x00be, 0x0122, 0x010a }
                : observation == 3 ? new int[] { 0x0122, 0x0122 }
                : new int[] { 0x0122, 0x01db, 0x00be };
        return concatInstructions(stackStringSetup(source), rawLength,
                scalar ? quadLiteral(target, 123) : stringLiteral(key), new int[] { opcode }, observe,
                new int[] { 0x0014 });
    }

    private static void testStackStringSearches() throws Exception {
        int[] scalar = { 2, 0, 1, 0, 0, 2, 4, 1 };
        int[] string = { 3, 0, 1, 0, 0, 0, 2 };
        for (int opcode = 0x0217; opcode <= 0x0218; opcode++) {
            for (int variant = 0; variant < (opcode == 0x0217 ? scalar.length : string.length); variant++) {
                for (int observation = 0; observation < 5; observation++) {
                    int expected = observation == 0 ? (opcode == 0x0217 ? scalar[variant] : string[variant])
                            : observation == 1 ? (variant == 4 ? 0 : variant == 6 ? 4 : variant == 7 ? -1 : 5)
                            : observation == 2 ? 0 : observation == 3 ? 77 : opcode == 0x0218 && variant == 2 ? 4 : 0;
                    CapturedRun result = runNumericMco(stackStringSearchFixture(opcode, variant, observation));
                    assertEquals("", result.stderr(), "stack search stderr");
                    assertEquals(expected, result.exitCode(), "stack search " + opcode + "/" + variant + "/" + observation);
                }
            }
        }
    }

    static int[] stringSearchFixture(int opcode, int variant, int observation) {
        int[] setup = { 0x00a0, 77 };
        boolean scalar = opcode <= 0x01d9;
        if (scalar && variant == 7) {
            return concatInstructions(setup, new int[] { 0x00a0, 'A', 0x0063, 0, 0, 0x0038, 0, 0, 1, 0 },
                    quadLiteral(-1, 123), new int[] { 0x01ec, 0x00a0, 'A', opcode },
                    observation == 1 ? new int[] { 0x0122 } : new int[0], new int[] { 0x0014 });
        }
        byte[] source = scalar ? (variant == 4 ? new byte[0] : variant == 5 ? new byte[] { (byte) 0x82 }
                : variant == 6 ? new byte[] { (byte) 0x82, 'A', 'A' }
                : new byte[] { 'A', (byte) 0x82, (byte) 0xa0, 'B', 'A' })
                : variant == 4 ? new byte[0] : variant == 9 ? new byte[] { 'a', 'a', 'a', 'b' }
                : new byte[] { 'a', (byte) 0x82, (byte) 0xa0, 'a', 'b' };
        if (variant == 10 && !scalar) {
            return concatInstructions(setup, new int[] { 0x01db, 0x00be, 0x0014 });
        }
        if (!scalar && (variant == 7 || variant == 8)) {
            setup = concatInstructions(setup, stringLiteral(source), stringLiteral(new byte[] { 'a' }),
                    new int[] { 0x01da, 0x0122 });
        }
        int[] input = stringLiteral(source);
        if (!scalar && variant == 6) {
            input = new int[] { 0x00a0, 'A', 0x0063, 0, 0, 0x00a0, 'B', 0x0063, 1, 0,
                    0x00a0, 'C', 0x0063, 2, 0, 0x0038, 0, 0, 1, 0 };
        }
        byte[] key = switch (variant) {
            case 1 -> new byte[] { (byte) 0xa0 };
            case 2 -> new byte[] { (byte) 0x82 };
            case 3, 8 -> new byte[0];
            case 5 -> new byte[] { 'a' };
            case 6 -> new byte[] { 'A', 'B', 'C' };
            case 7 -> new byte[] { 'Z' };
            case 9 -> new byte[] { 'a', 'a', 'b' };
            default -> new byte[] { 'a', 'b' };
        };
        int target = variant == 1 ? 0x182a0 : variant == 2 ? 0x1a0 : variant == 3 ? 0x1ff41
                : variant == 5 ? 0x82 : 'A';
        int[] search = concatInstructions(input, scalar ? quadLiteral(target, 123) : stringLiteral(key),
                new int[] { opcode == 0x01db ? 0x01da : opcode });
        int[] observe = observation == 0 ? new int[0] : observation == 1 ? new int[] { 0x0122 }
                : observation == 2 ? new int[] { 0x0122, 0x01db, 0x00be }
                : new int[] { 0x0122, 0x01db, 0x008f, 0x00be, 0x0122 };
        if (opcode == 0x01db) {
            observe = observation == 0 ? new int[] { 0x0122, 0x01db, 0x00be }
                    : observation == 1 ? new int[] { 0x0122 }
                    : new int[] { 0x0122, 0x01db, 0x008f, 0x00be, 0x0122 };
        }
        return concatInstructions(setup, search, observe, new int[] { 0x0014 });
    }

    private static void testStringSearches() throws Exception {
        int[][] scalar = {
                { 1, 3, 3, 1, 0, 1, 2 }, { 1, 3, 3, 1, 0, 1, 1 }, { 1, 2, 0, 0, 0, 1, 2 }
        };
        for (int opcode = 0x01d7; opcode <= 0x01d9; opcode++) {
            for (int variant = 0; variant < 7; variant++) {
                for (int observation = 0; observation < 2; observation++) {
                    CapturedRun result = runNumericMco(stringSearchFixture(opcode, variant, observation));
                    assertEquals("", result.stderr(), "character search stderr");
                    assertEquals(observation == 0 ? scalar[opcode - 0x01d7][variant] : 77,
                            result.exitCode(), "character search position/stack");
                }
            }
        }
        int[] normal = { 3, 0, 0, 0, 0, 1, 0, 0, 0, 2 };
        int[] raw = { 4, 3, 2, 0, 0, 1, 1, 0, 0, 2 };
        int[] remainder = { 0, 0, 0, 0, 0, 4, 0, 4, 4, 0 };
        for (int opcode : new int[] { 0x01da, 0x01db, 0x01dc }) {
            for (int variant = 0; variant < 10; variant++) {
                for (int observation = 0; observation < 3; observation++) {
                    int remaining = opcode == 0x01dc && variant != 7 && variant != 8 ? 0 : remainder[variant];
                    if (opcode == 0x01db && observation == 2 && remaining == 0) {
                        continue;
                    }
                    CapturedRun result = runNumericMco(stringSearchFixture(opcode, variant, observation));
                    int expected = observation == 1 ? 77 : opcode == 0x01db
                            ? (observation == 0 ? remaining : 0x82)
                            : observation == 2 ? remaining : opcode == 0x01dc ? raw[variant] : normal[variant];
                    assertEquals("", result.stderr(), "string search stderr");
                    assertEquals(expected, result.exitCode(), "search/remainder " + opcode + "/" + variant + "/" + observation);
                }
            }
        }
        CapturedRun initial = runNumericMco(stringSearchFixture(0x01db, 10, 0));
        assertEquals("", initial.stderr(), "initial remainder stderr");
        assertEquals(0, initial.exitCode(), "initial remainder length");
        CapturedRun boundedMatch = runNumericMco(stringSearchFixture(0x01d7, 7, 0));
        assertEquals("", boundedMatch.stderr(), "early byte match stderr");
        assertEquals(1, boundedMatch.exitCode(), "byte search stops before accessing unused declared range");
        CapturedRun bounds = runNumericMco(concatInstructions(new int[] { 0x00a0, 'a', 0x0063, 15, 0,
                0x0038, 15, 0, 1, 0 }, stringLiteral(new byte[] { 'a', 'b' }), new int[] { 0x01dc, 0x0017 }));
        assertContains(bounds.stderr(), "exceeds the available region", "raw search physical bounds");
        for (int[] test : new int[][] {
                { 0x01da, 0, 1 }, { 0x01da, 1, -2 }, { 0x01dc, 0, 1 }, { 0x01dc, 1, 0 },
                { 0x0218, 1, -2 }, { 0x0218, 2, -1 }
        }) {
            CapturedRun result = runNumericMco(earlyStringSearchFixture(test[0], test[1]));
            assertEquals("", result.stderr(), "early compound search stderr");
            assertEquals(test[2], result.exitCode(), "compound search stops before reading unused declared range");
        }
    }

    static int[] earlyStringSearchFixture(int opcode, int observation) {
        int[] observe = observation == 0 ? new int[0]
                : observation == 1 ? new int[] { 0x0122, 0x01db, 0x00be }
                : new int[] { 0x0122, 0x00be };
        return concatInstructions(new int[] { 0x00a0, 77, 0x00a0, 'A', 0x0063, 0, 0,
                        0x0038, 0, 0, 1, 0 }, quadLiteral(-1, 123), new int[] { 0x01ec },
                stringLiteral(new byte[] { 'A' }), new int[] { opcode }, observe, new int[] { 0x0014 });
    }

    static int[] stringDifferenceFixture(int opcode, int variant, int observation) {
        int[] starts = { 7, 3, 5, 5, 11, 5, 12, 7, 3 };
        int[] lengths = { 4, 4, 2, 8, 0, 6, 0, 0, 0 };
        boolean slice = opcode == 0x0219 || opcode == 0x021b;
        int[] observe = observation == 0 ? (slice ? new int[] { 0x00be } : new int[0])
                : observation == 1 ? (slice ? new int[] { 0x00be, 0x0122, 0x0038, 5, 0, 0, 0,
                        0x00be, 0x0122, 0x010a } : new int[] { 0x00ba })
                : new int[] { 0x0122 };
        return concatInstructions(new int[] { 0x00a0, 77, 0x0038, 5, 0, variant == 7 ? 0 : 6, 0,
                0x0038, starts[variant], 0, lengths[variant], 0, opcode }, observe, new int[] { 0x0014 });
    }

    private static void testStringDifferences() throws Exception {
        int[][] counts = { { 2, 0, 0, 0, 6, 0, 7, 2, 0 },
                { 0, 4, 4, 0, 0, 0, 0, 0, 8 }, { 4, 8, 6, 6, 0, 6, 0, 0, 8 } };
        int[] rightAddresses = { 6, 2, 2, 8, 6, 6, 7, 2, -2 };
        for (int opcode = 0x0219; opcode <= 0x021d; opcode++) {
            for (int variant = 0; variant < 9; variant++) {
                for (int observation = 0; observation < 3; observation++) {
                    int expected = observation == 0 ? counts[(opcode - 0x0219) / 2][variant]
                            : observation == 1 ? (opcode == 0x021b ? rightAddresses[variant] : 0) : 77;
                    CapturedRun result = runNumericMco(stringDifferenceFixture(opcode, variant, observation));
                    assertEquals("", result.stderr(), "string difference stderr");
                    assertEquals(expected, result.exitCode(), "string difference " + opcode + "/" + variant + "/" + observation);
                }
            }
        }
        CapturedRun differentRegions = runNumericMco(concatInstructions(stringLiteral(new byte[] { 'a' }),
                new int[] { 0x0038, 0, 0, 1, 0, 0x0219, 0x0017 }));
        assertContains(differentRegions.stderr(), "same memory region", "unrelated string address diagnostic");
    }

    static int[] byteSliceFixture(int opcode, int variant, int observation) {
        int[] requests = { 1, 0, -1, 2, 6 };
        int[] observe = observation == 0 ? new int[] { 0x00be }
                : observation == 1 ? new int[] { 0x00be, 0x0122, 0x0038, 9, 0, 0, 0,
                        0x00be, 0x0122, 0x010a }
                : new int[] { 0x0122 };
        return concatInstructions(stackStringSetup(stringCutContent(1)), quadLiteral(requests[variant], 123),
                new int[] { opcode }, observe, new int[] { 0x0014 });
    }

    private static void testByteSlices() throws Exception {
        int[] counts = { 1, 0, 5, 2, 5 };
        for (int opcode : new int[] { 0x021e, 0x021f }) {
            for (int variant = 0; variant < counts.length; variant++) {
                for (int observation = 0; observation < 3; observation++) {
                    CapturedRun result = runNumericMco(byteSliceFixture(opcode, variant, observation));
                    assertEquals("", result.stderr(), "byte slice stderr");
                    assertEquals(observation == 0 ? counts[variant]
                            : observation == 1 ? (opcode == 0x021f ? 5 - counts[variant] : 0) : 77,
                            result.exitCode(), "byte slice");
                }
            }
        }
    }

    static int[] unicodeScalarFixture(int variant, int observation) {
        int[] values = { 0, 65, 0x3042, 0xd800, 0x1f642, -1 };
        int[] observe = observation == 0 ? new int[] { 0x00be }
                : observation == 1 ? new int[] { 0x0090, 0x00be, 0x0122 }
                : observation == 2 ? new int[] { 0x0122 }
                : observation == 3 ? new int[] { 0x0122, 0x00ba }
                : new int[] { 0x0122, 0x0122 };
        return concatInstructions(new int[] { 0x00a0, 77 }, quadLiteral(values[variant], 123),
                new int[] { 0x0220 }, observe, new int[] { 0x0014 });
    }

    private static void testUnicodeCharacterDescriptor() throws Exception {
        int[] values = { 0, 65, 0x3042, 0xd800, 0x1f642, -1 };
        for (int variant = 0; variant < values.length; variant++) {
            for (int observation = 0; observation < 5; observation++) {
                int stored = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN ? values[variant]
                        : Short.toUnsignedInt(Short.reverseBytes((short) values[variant]));
                CapturedRun result = runNumericMco(unicodeScalarFixture(variant, observation));
                assertEquals("", result.stderr(), "Unicode character descriptor stderr");
                assertEquals(observation == 0 ? 2 : observation == 1 ? stored & 0xffff
                        : observation == 2 ? stored : observation == 3 ? 123 : 77,
                        result.exitCode(), "Unicode character descriptor");
            }
        }
    }

    private static void testUnicodeLimits() throws Exception {
        int[] lengths = { 2, 0, 2, 0, 0, 3 };
        for (int opcode : new int[] { 0x0221, 0x0222 }) {
            for (int variant = 0; variant < lengths.length; variant++) {
                for (int observation = 0; observation < 4; observation++) {
                    if (observation == 2 && lengths[variant] == 0) {
                        continue;
                    }
                    int first = opcode == 0x0221 && variant == 0 ? 'B'
                            : opcode == 0x0221 && variant == 2 ? 0x82 : 'A';
                    CapturedRun result = runNumericMco(stringLimitFixture(opcode, variant, observation));
                    assertEquals("", result.stderr(), "Unicode limit stderr");
                    assertEquals(observation == 0 ? (variant < 4 ? 1 : 0)
                            : observation == 1 ? lengths[variant] : observation == 2 ? first : 77,
                            result.exitCode(), "Unicode limit");
                }
            }
        }
    }

    static int[] unicodeStoreFixture(int variant, int observation) {
        return stringStorageFixture(0x0167, variant, observation, 0x0223);
    }

    static int[] unicodeEditFixture(int opcode, int variant, int observation) {
        return stringEditFixture(0x0177 + opcode - 0x0224, variant, observation, opcode);
    }

    static int[] unicodeRawStorageFixture(int opcode, int variant, int observation) {
        int capacity = variant == 12 ? 1 : 3;
        int[] source = concatInstructions(stringLiteral(new byte[] { 'A', 0, 'B' }),
                variant == 11 ? new int[0]
                        : concatInstructions(quadLiteral(-1, 123), new int[] { 0x01ec }));
        int[] target = opcode == 0x0223
                ? concatInstructions(new int[] { 0x0038, 0, 0, capacity, 0 },
                        variant == 11 ? concatInstructions(quadLiteral(-1, 123), new int[] { 0x01ec })
                                : new int[0],
                        new int[] { opcode })
                : opcode == 0x0228 ? new int[] { opcode, capacity, 0 } : new int[] { opcode };
        int[] observe = observation == 0 ? new int[] { 0x004e, 0, 0 }
                : new int[] { 0x004c, 8, 0 };
        return concatInstructions(new int[] { 0x00a0, 77, 0x001a, 0x00a0, 127, 0x0038, 0, 0, 16, 0,
                        0x00a0, 16, 0x013e, 0x00a0, 0, 0x0065, 0, 0, 0x00a0, 0, 0x0065, 4, 0,
                        0x0038, 0, 0, capacity, 0, 0x006d, 0 },
                opcode == 0x0229 ? new int[] { 0x003a } : new int[] { 0x0036, 0, 0 },
                source, target, observe, new int[] { 0x0014 });
    }

    private static void testUnicodeStorageAndEdits() throws Exception {
        for (int opcode : new int[] { 0x0223, 0x0228, 0x0229 }) {
            for (int variant = 10; variant <= 12; variant++) {
                for (int observation = 0; observation < 2; observation++) {
                    CapturedRun result = runNumericMco(unicodeRawStorageFixture(opcode, variant, observation));
                    assertEquals("", result.stderr(), "raw Unicode storage stderr");
                    assertEquals(observation == 0 ? (variant == 10 ? 2 : variant == 11 ? 3 : 0)
                            : variant == 12 ? 127 : 'A', result.exitCode(), "raw Unicode storage");
                }
            }
        }
        for (int variant = 0; variant < 6; variant++) {
            int fitted = variant == 1 ? 2 : variant >= 2 && variant <= 4 ? 0 : 3;
            for (int observation = 0; observation < 8; observation++) {
                CapturedRun result = runNumericMco(unicodeStoreFixture(variant, observation));
                assertEquals("", result.stderr(), "Unicode storage stderr");
                assertEquals(observation == 0 ? fitted : observation == 4 ? 0 : observation == 7 ? 77
                        : observation >= 5 ? 127 : observation <= fitted ? 'A' + observation - 1 : 127,
                        result.exitCode(), "Unicode storage");
            }
        }
        for (int opcode = 0x0224; opcode <= 0x022b; opcode++) {
            int group = (opcode - 0x0224) / 2;
            boolean left = (group & 1) != 0;
            for (int variant = 0; variant < 4; variant++) {
                int originalMargin = variant == 2 ? 1 : variant == 3 ? 0 : 2;
                int length = variant < 2 ? 4 : 2;
                int margin = left && variant < 2 ? 0 : originalMargin;
                byte[] body = new byte[6];
                Arrays.fill(body, (byte) 127);
                body[originalMargin] = 'a';
                body[originalMargin + 1] = 'b';
                if (variant < 2) {
                    int start = left ? 0 : 4;
                    body[start] = (byte) (group < 2 ? variant == 0 ? 'Z' : 0xa0
                            : variant == 0 ? (left ? 'Y' : 'X') : left ? 0xa0 : 0x82);
                    body[start + 1] = (byte) (group < 2 ? variant == 0 ? 0 : 0x82
                            : variant == 0 ? (left ? 'Z' : 'Y') : left ? 'X' : 0xa0);
                }
                for (int observation : new int[] { 0, 1, 2, 4, 5, 6, 8, 9, 10, 11, 12, 13 }) {
                    int expected = observation == 0 ? length : observation == 1 ? margin
                            : observation == 2 ? Byte.toUnsignedInt(body[margin]) : observation == 4 ? 127
                            : observation == 5 ? ((opcode & 1) != 0 ? variant == 2 ? 4 : variant == 3 ? 2 : 6 : length)
                            : observation == 6 ? 77 : Byte.toUnsignedInt(body[observation - 8]);
                    CapturedRun result = runNumericMco(unicodeEditFixture(opcode, variant, observation));
                    assertEquals("", result.stderr(), "Unicode edit stderr");
                    assertEquals(expected, result.exitCode(), "Unicode edit " + opcode + "/" + variant + "/" + observation);
                }
            }
        }
    }

    private static byte[] unicodeContent(int variant) {
        return switch (variant) {
            case 1 -> new byte[] { 0x41, 0, 0x42, 0x30, 0x7f };
            case 2 -> new byte[0];
            case 3 -> new byte[] { (byte) 0x82 };
            case 4 -> new byte[] { 0, (byte) 0xd8, 0, (byte) 0xdc };
            default -> new byte[] { 0x41, 0, 0x42, 0x30, 0, (byte) 0xd8 };
        };
    }

    private static int unicodeRequest(int variant) {
        return new int[] { 1, 2, 1, 1, -1, 0x80000000, 0x80000001, 0, -1 }[variant];
    }

    static int[] unicodeCutFixture(int opcode, int variant, int observation) {
        boolean stack = opcode >= 0x0250;
        int group = stack ? opcode - 0x0250 : (opcode - 0x022c) / 3;
        int storage = stack ? 3 : (opcode - 0x022c) % 3;
        boolean multiple = group >= 4;
        boolean extract = group >= 2 && group <= 6;
        return concatInstructions(stack ? stackStringSetup(unicodeContent(variant))
                        : stringVariableSetup(storage, unicodeContent(variant), 7),
                multiple ? quadLiteral(unicodeRequest(variant), 123) : new int[0], new int[] { opcode },
                stack ? stackStringObservation(multiple, extract, observation)
                        : stringVariableObservation(storage, multiple, extract, observation),
                new int[] { 0x0014 });
    }

    static int unicodeCutExpected(int opcode, int variant, int observation) {
        boolean stack = opcode >= 0x0250;
        int group = stack ? opcode - 0x0250 : (opcode - 0x022c) / 3;
        int storage = stack ? 3 : (opcode - 0x022c) % 3;
        boolean right = group == 1 || group == 3 || group == 5 || group == 8;
        byte[] content = unicodeContent(variant);
        int count = group < 4 ? new int[] { 2, 2, 0, 0, 2, 2, 2, 2, 2 }[variant]
                : group == 6 ? new int[] { 0, 2, 0, 0, 4, 6, 0, 0, 6 }[variant]
                : new int[] { 2, 4, 0, 1, 4, 0, 2, 0, 6 }[variant];
        int removed = group == 6 ? new int[] { 2, 4, 0, 0, 4, 6, 2, 0, 6 }[variant] : count;
        int start = right ? content.length - count : 0;
        int length = content.length - removed;
        int pointer = stack ? content.length : storage == 2 ? 7 : length;
        int scalar = group >= 4 || count == 0 ? 0 : Byte.toUnsignedInt(content[start])
                | (Byte.toUnsignedInt(content[start + 1]) << 8);
        return observation == 0 ? length : observation == 1 ? 1 + (right ? 0 : removed)
                : observation == 2 ? (group >= 4 ? count : scalar)
                : observation == 3 ? (group >= 4 ? Byte.toUnsignedInt(content[start]) : 0)
                : observation == 4 ? (content.length == 0 ? 127 : Byte.toUnsignedInt(content[0]))
                : observation == 5 ? (pointer >>> (ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN ? 0 : 24)) & 0xff
                : observation == 6 ? 77 : observation == 7
                        ? (content.length == 6 ? Byte.toUnsignedInt(content[5]) : 127) : start;
    }

    private static void testUnicodeCuts() throws Exception {
        for (int opcode = 0x022c; opcode <= 0x0258; opcode++) {
            if (opcode >= 0x0247 && opcode < 0x0250) {
                continue;
            }
            int group = opcode >= 0x0250 ? opcode - 0x0250 : (opcode - 0x022c) / 3;
            boolean multiple = group >= 4;
            boolean extract = group >= 2 && group <= 6;
            for (int variant = 0; variant < 9; variant++) {
                for (int observation = 0; observation < 9; observation++) {
                    if ((observation == 2 || observation == 3 || observation == 8) && !extract
                            || observation == 8 && !multiple
                            || observation == 3 && multiple && unicodeCutExpected(opcode, variant, 2) == 0) {
                        continue;
                    }
                    CapturedRun result = runNumericMco(unicodeCutFixture(opcode, variant, observation));
                    assertEquals("", result.stderr(), "Unicode cut stderr");
                    assertEquals(unicodeCutExpected(opcode, variant, observation), result.exitCode(),
                            "Unicode cut " + opcode + "/" + variant + "/" + observation);
                }
            }
        }
    }

    static int[] unicodeQueryFixture(int opcode, int variant, int observation) {
        boolean retain = opcode >= 0x0259;
        int base = retain ? 0x0248 + opcode - 0x0259 : opcode;
        boolean slice = base >= 0x024c;
        int[] observe = observation == 0 ? (slice ? new int[] { 0x00be } : new int[0])
                : observation == 1 ? (retain ? new int[] { 0x0122, 0x00be } : new int[] { 0x0122 })
                : observation == 2 ? (slice ? new int[] { 0x00be, 0x0122, 0x0038, 9, 0, 0, 0,
                        0x00be, 0x0122, 0x010a } : new int[] { 0x00ba })
                : observation == 3 ? (retain ? new int[] { 0x0122, 0x0122 } : new int[] { 0x0122 })
                : observation == 4 ? (retain
                        ? new int[] { 0x0122, 0x00be, 0x0122, 0x0038, 9, 0, 0, 0, 0x00be, 0x0122, 0x010a }
                        : new int[] { 0x0122, 0x0045 })
                : new int[] { 0x008f, 0x00be, 0x0122 };
        return concatInstructions(stackStringSetup(unicodeContent(variant)),
                base >= 0x024a ? quadLiteral(unicodeRequest(variant), 123) : new int[0],
                new int[] { opcode }, observe, new int[] { 0x0014 });
    }

    static int unicodeQueryExpected(int opcode, int variant, int observation) {
        boolean retain = opcode >= 0x0259;
        int base = retain ? 0x0248 + opcode - 0x0259 : opcode;
        int[][] values = {
                { 3, 2, 0, 0, 2, 3, 3, 3, 3 },
                { 65, 65, 0, 0, 55296, 65, 65, 65, 65 },
                { 55296, 32560, 0, 0, 56320, 55296, 55296, 55296, 55296 },
                { 65, 12354, 0, 0, 0, 0, 65, 0, 0 },
                { 55296, 16896, 0, 0, 0, 0, 55296, 0, 0 },
                { 2, 4, 0, 1, 4, 0, 2, 0, 6 },
                { 2, 4, 0, 1, 4, 0, 2, 0, 6 }
        };
        byte[] content = unicodeContent(variant);
        int value = values[base - 0x0247][variant];
        int start = base == 0x024d ? content.length - value : 0;
        return observation == 0 ? value : observation == 1 ? (retain ? content.length : 77)
                : observation == 2 ? start : observation == 3 ? 77
                : observation == 4 ? (retain ? 0 : content.length) : Byte.toUnsignedInt(content[start]);
    }

    private static void testUnicodeQueries() throws Exception {
        for (int opcode : new int[] { 0x0247, 0x0248, 0x0249, 0x024a, 0x024b, 0x024c, 0x024d,
                0x0259, 0x025a, 0x025b, 0x025c, 0x025d, 0x025e }) {
            boolean slice = opcode == 0x024c || opcode == 0x024d || opcode >= 0x025d;
            for (int variant = 0; variant < 9; variant++) {
                for (int observation = 0; observation < (slice ? 6 : 5); observation++) {
                    if (observation == 5 && unicodeQueryExpected(opcode, variant, 0) == 0) {
                        continue;
                    }
                    CapturedRun result = runNumericMco(unicodeQueryFixture(opcode, variant, observation));
                    assertEquals("", result.stderr(), "Unicode query stderr");
                    assertEquals(unicodeQueryExpected(opcode, variant, observation), result.exitCode(),
                            "Unicode query " + opcode + "/" + variant + "/" + observation);
                }
            }
        }
        CapturedRun count = runNumericMco(concatInstructions(new int[] { 0x0038, 0, 0, 1, 0 },
                quadLiteral(-1, 123), new int[] { 0x01ec, 0x0247, 0x0014 }));
        assertEquals("", count.stderr(), "raw Unicode count stderr");
        assertEquals(Integer.MAX_VALUE, count.exitCode(), "raw Unicode count uses unsigned byte length");
        CapturedRun bounds = runNumericMco(0x0038, 15, 0, 2, 0, 0x0248, 0x0017);
        assertContains(bounds.stderr(), "exceeds the available region", "Unicode character bounds");
    }

    static int[] unicodeSearchFixture(int opcode, int variant, int observation) {
        boolean retain = opcode >= 0x025f;
        boolean scalar = opcode == 0x024e || opcode == 0x025f;
        byte[] source = variant == 4 ? new byte[0]
                : variant == 6 ? new byte[] { 'a', 0, 'a', 0, 'a', 0, 'b', 0 }
                : variant == 7 ? new byte[] { 'a', 0 }
                : variant == 1 ? new byte[] { 'a', 0, 'a', 0, 'b', 0, 0x7f }
                : new byte[] { 'a', 0, 'a', 0, 'b', 0 };
        byte[] key = variant == 1 ? new byte[] { 'a', 0, 0x7f } : variant == 2 ? new byte[] { 'b', 0 }
                : variant == 3 || variant == 8 ? new byte[] { 'x', 0 }
                : variant == 5 ? new byte[] { 0x7f } : variant == 9 ? new byte[0]
                : variant == 6 ? new byte[] { 'a', 0, 'a', 0, 'b', 0 }
                : variant == 7 ? new byte[] { 'a', 0 } : new byte[] { 'a', 0, 'b', 0 };
        int target = variant == 1 || variant == 7 || variant == 9 ? 'a'
                : variant == 3 || variant == 8 ? 'x' : variant == 5 ? 0x7f : 0x10062;
        int[] setup = { 0x00a0, 77, 0x0036, 0, 0 };
        if (variant == 8 || variant == 9) {
            setup = concatInstructions(setup, stringLiteral(new byte[] { 'a', 0, 'a', 0, 'b', 0 }),
                    stringLiteral(new byte[] { 'a', 0 }), new int[] { 0x024f, 0x0122 });
        }
        for (int i = 0; i < source.length; i++) {
            setup = concatInstructions(setup, new int[] { 0x00a0, Byte.toUnsignedInt(source[i]), 0x0063, i, 0 });
        }
        int[] observe = observation == 0 ? new int[0]
                : observation == 1 ? (retain ? new int[] { 0x0122, 0x00be } : new int[] { 0x0122 })
                : observation == 2 ? (retain ? new int[] { 0x0122, 0x00be, 0x0122, 0x0038, 0, 0, 0, 0,
                        0x00be, 0x0122, 0x010a } : new int[] { 0x00ba })
                : observation == 3 ? (retain ? new int[] { 0x0122, 0x0122 } : new int[] { 0x0122 })
                : new int[] { 0x0122, 0x01db, 0x00be };
        return concatInstructions(setup, new int[] { 0x0038, 0, 0, source.length, 0 },
                variant == 7 ? concatInstructions(quadLiteral(-1, 123), new int[] { 0x01ec }) : new int[0],
                scalar ? quadLiteral(target, 123) : stringLiteral(key), new int[] { opcode }, observe,
                new int[] { 0x0014 });
    }

    static int unicodeSearchExpected(int opcode, int variant, int observation) {
        boolean retain = opcode >= 0x025f;
        boolean scalar = opcode == 0x024e || opcode == 0x025f;
        int[] positions = scalar ? new int[] { 3, 1, 3, 0, 0, 0, 4, 1, 0, 1 }
                : new int[] { 2, 1, 3, 0, 0, 0, 2, 1, 0, 0 };
        return observation == 0 ? positions[variant]
                : observation == 1 ? (retain ? variant == 4 ? 0 : variant == 6 ? 8
                        : variant == 7 ? -1 : variant == 1 ? 7 : 6 : 77)
                : observation == 2 ? 0 : observation == 3 ? 77
                : variant >= 8 ? 4 : scalar ? 0 : variant == 1 ? 4 : variant == 7 ? -4 : 0;
    }

    private static void testUnicodeSearches() throws Exception {
        for (int opcode : new int[] { 0x024e, 0x024f, 0x025f, 0x0260 }) {
            for (int variant = 0; variant < 10; variant++) {
                for (int observation = 0; observation < 5; observation++) {
                    CapturedRun result = runNumericMco(unicodeSearchFixture(opcode, variant, observation));
                    assertEquals("", result.stderr(), "Unicode search stderr");
                    assertEquals(unicodeSearchExpected(opcode, variant, observation), result.exitCode(),
                            "Unicode search " + opcode + "/" + variant + "/" + observation);
                }
            }
        }
    }

    static int[] stringComparisonFixture(int opcode, int variant, int observation) {
        byte[][] left = { { 'a', 'b' }, { 'a' }, { 'a', 'b' }, { (byte) 0x81, 0x40 }, { 'a' },
                { (byte) 0x82, (byte) 0x81 }, { (byte) 0x81, 'a' }, {}, {}, { 0, (byte) 0xff } };
        byte[][] right = { { 'a', 'b' }, { 'a', 'b' }, { 'a' }, { (byte) 0x82 }, { 'A' },
                { (byte) 0x82, 0x60 }, { (byte) 0x81, 'A' }, {}, { 'A' }, { 0, (byte) 0xfe } };
        return concatInstructions(new int[] { 0x00a0, 77 }, stringLiteral(left[variant]), stringLiteral(right[variant]),
                new int[] { opcode }, observation == 1 ? new int[] { 0x00ba }
                        : observation == 2 ? new int[] { 0x0122 } : new int[0], new int[] { 0x0014 });
    }

    private static void testStringComparisons() throws Exception {
        int[] ordering = { 0, 1, 2, 1, 2, 2, 2, 0, 1, 2 };
        for (int opcode = 0x01dd; opcode <= 0x01e0; opcode++) {
            for (int variant = 0; variant < 10; variant++) {
                int value = opcode == 0x01dd ? (variant == 0 || variant == 7 ? 1 : 0)
                        : variant == 3 && opcode >= 0x01df ? 2 : variant == 4 && opcode == 0x01e0 ? 0 : ordering[variant];
                for (int observation = 0; observation < 3; observation++) {
                    CapturedRun result = runNumericMco(stringComparisonFixture(opcode, variant, observation));
                    assertEquals("", result.stderr(), "comparison stderr");
                    assertEquals(observation == 0 ? value : observation == 1 ? 0 : 77,
                            result.exitCode(), "byte/character/filename order");
                }
            }
        }
    }

    static int[] characterScalarFixture(int opcode, int input, int observation) {
        boolean digit = opcode == 0x01f1 || opcode == 0x01f2;
        int[] observe = observation == 3 ? new int[0] : concatInstructions(digit ? new int[] { 0x0122 } : new int[0],
                observation == 1 ? new int[] { 0x00ba } : observation == 2 ? new int[] { 0x0122 } : new int[0]);
        return concatInstructions(new int[] { 0x00a0, 77 }, quadLiteral(input, 123),
                new int[] { opcode }, observe, new int[] { 0x0014 });
    }

    static int[][] characterScalarCases() {
        return new int[][] {
                { 0x01e1, 0x80, 0 }, { 0x01e1, 0x81, 1 }, { 0x01e1, 0x9f, 1 }, { 0x01e1, 0xa0, 0 },
                { 0x01e1, 0xdf, 0 }, { 0x01e1, 0xe0, 1 }, { 0x01e1, 0x10081, 1 },
                { 0x01e2, 0x7f, 0 }, { 0x01e2, 0x80, 1 }, { 0x01e2, 0xa1, 1 }, { 0x01e2, 0x10000, 0 },
                { 0x01e3, 0x9f, 1 }, { 0x01e3, 0xa0, 0 }, { 0x01e3, 0xe0, 1 },
                { 0x01e4, 0xff, 0 }, { 0x01e4, 0x100, 1 }, { 0x01e4, 0x100ff, 0 },
                { 0x01e5, 0xa0, 0 }, { 0x01e5, 0xa1, 1 }, { 0x01e5, 0xdf, 1 }, { 0x01e5, 0xe0, 0 },
                { 0x01e5, 0x1a1, 0 }, { 0x01e6, 0xff, 1 }, { 0x01e6, 0x100, 2 }, { 0x01e6, 0x100ff, 1 },
                { 0x01e7, 0xa1, 1 }, { 0x01e7, 0x8281, 2 },
                { 0x01e8, 0, 1 }, { 0x01e8, 0x2c, 1 }, { 0x01e8, 0x8141, 1 }, { 0x01e8, 0x8142, 0 },
                { 0x01e8, 0x8120, 0 },
                { 0x01ee, 0x82a0, 0x2422 }, { 0x01ee, 0x41, 0x41 }, { 0x01ee, 0x10041, 0x10041 },
                { 0x01ee, 0xffff, 0x9e81 },
                { 0x01ef, 0x2422, 0x82a0 }, { 0x01ef, 0x41, 0x41 }, { 0x01ef, 0x10041, 0x10041 },
                { 0x01ef, 0xffff, 0x301e },
                { 0x01f0, 0x10061, 0x41 }, { 0x01f0, 0x8281, 0x8260 }, { 0x01f0, 0x829a, 0x8279 },
                { 0x01f0, 0x829b, 0x829b }, { 0x01f0, 0x81, 0x81 },
                { 0x01f1, '7', 7, 1 }, { 0x01f1, 0x824f, 0, 1 }, { 0x01f1, 0x8258, 9, 1 },
                { 0x01f1, 'A', 0, 0 }, { 0x01f1, 0xffff, 0, 0 },
                { 0x01f2, 'a', 10, 1 }, { 0x01f2, 'F', 15, 1 }, { 0x01f2, 'G', 0, 0 },
                { 0x01f2, 0x8286, 15, 1 }, { 0x01f2, 0x8260, 10, 1 },
                { 0x01f3, 0x60, 0x8140 }, { 0x01f3, 0x7e, 0x8150 }, { 0x01f3, 0xa0, 0x8140 },
                { 0x01f3, 0x7f, 0x7f }, { 0x01f3, 0x80, 0x80 }, { 0x01f3, 0xdf, 0x814b },
                { 0x01f3, -1, -1 }, { 0x01f3, 0x18341, 0x18341 }, { 0x01f3, 0x10061, 0x8281 },
                { 0x01f4, '[', 1 }, { 0x01f4, 0x8142, 1 }, { 0x01f4, 0xa1, 1 },
                { 0x01f4, '"', 0 }, { 0x01f4, 0x8145, 0 }, { 0x01f4, 0x81a6, 0 }, { 0x01f4, 0x8140, 1 }
        };
    }

    private static void testCharacterScalars() throws Exception {
        for (int[] test : characterScalarCases()) {
            for (int observation = 0; observation < (test.length == 4 ? 4 : 3); observation++) {
                CapturedRun result = runNumericMco(characterScalarFixture(test[0], test[1], observation));
                assertEquals("", result.stderr(), "character scalar stderr");
                assertEquals(observation == 0 ? test[2] : observation == 1 ? 123 : observation == 2 ? 77 : test[3],
                        result.exitCode(), "character conversion value/fraction/stack " + test[0] + "/" + test[1]);
            }
        }
    }

    static int[] stringSizeFixture(int opcode, int variant, int observation) {
        boolean retained = opcode == 0x01e9 || opcode == 0x01f5 || opcode == 0x01f6;
        boolean scalar = opcode == 0x01ea || opcode == 0x01eb;
        int length = variant == 1 ? 0 : variant == 3 ? -1 : 5;
        int requested = variant == 0 ? 2 : variant == 1 ? 0 : variant == 2 ? -1 : 9;
        int[] observe = observation == 0 ? (scalar || retained ? new int[0] : new int[] { 0x00be })
                : observation == 1 ? (retained ? new int[] { 0x0122, 0x0122 } : new int[] { 0x0122 })
                : observation == 2 ? concatInstructions(retained ? new int[] { 0x0122 } : new int[0],
                        new int[] { 0x00be })
                : observation == 3 ? concatInstructions(retained ? new int[] { 0x0122 } : new int[0],
                        new int[] { 0x00be, 0x0122, 0x0038, 3, 0, 0, 0, 0x00be, 0x0122, 0x0114 })
                : concatInstructions(retained ? new int[] { 0x0122, 0x0122 } : new int[] { 0x0122 },
                        new int[] { 0x0045 });
        return concatInstructions(new int[] { 0x00a0, 77, 0x00a0, 11, 0x0063, 0, 0, 0x0036, 0, 0,
                        0x0038, 3, 0 }, mcodeIntWords(length < 0 ? 5 : length),
                length < 0 ? concatInstructions(quadLiteral(length, 123), new int[] { 0x01ec }) : new int[0],
                opcode == 0x01ec || opcode == 0x01ed ? quadLiteral(requested, 123) : new int[0],
                new int[] { opcode }, observe, new int[] { 0x0014 });
    }

    private static void testStringSizes() throws Exception {
        for (int opcode : new int[] { 0x01e9, 0x01ea, 0x01eb, 0x01ec, 0x01ed, 0x01f5, 0x01f6 }) {
            for (int variant = 0; variant < 4; variant++) {
                int original = variant == 1 ? 0 : variant == 3 ? -1 : 5;
                int changed = opcode == 0x01ec ? new int[] { 2, 0, -1, 9 }[variant]
                        : opcode == 0x01ed ? new int[] { 3, 0, 0, -10 }[variant] : original;
                int value = opcode == 0x01f5 ? (original == 0 ? 1 : 0)
                        : opcode == 0x01f6 ? (original == 0 ? 0 : 1) : changed;
                for (int observation = 0; observation < 5; observation++) {
                    if ((opcode == 0x01ea || opcode == 0x01eb) && (observation == 2 || observation == 3)) {
                        continue;
                    }
                    CapturedRun result = runNumericMco(stringSizeFixture(opcode, variant, observation));
                    assertEquals("", result.stderr(), "size operation stderr");
                    assertEquals(observation == 0 ? value : observation == 1 ? 77
                            : observation == 2 ? changed : observation == 3 ? 1 : 11,
                            result.exitCode(), "size/descriptor/stack/pointer");
                }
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

    static byte[] createMcoWithLoc(ByteOrder fileOrder, int locTarget, int[] instructions, int stackBytes) {
        byte[] mco = createMcoWithLoc(fileOrder, locTarget, instructions);
        writeUnsignedInt(mco, mco.length - McoLoader.FOOTER_SIZE + 24, stackBytes, fileOrder);
        return mco;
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
        expectThrows(IndexOutOfBoundsException.class, () -> access.pointMcode(code, 9));
        assertEquals(0x12345678L, access.readUnsignedInt(ByteOrder.LITTLE_ENDIAN),
                "failed M-code selection preserves the previous access");
        access.pointMcode(code, 8);
        expectThrows(IndexOutOfBoundsException.class, access::peekUnsignedByte);
        expectThrows(IndexOutOfBoundsException.class, () -> access.writeCurrentByte(1));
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
        CapturedBytes result = runDispatcherBytes(args);
        return new CapturedRun(result.exitCode(), new String(result.stdout(), StandardCharsets.UTF_8),
                new String(result.stderr(), StandardCharsets.UTF_8));
    }

    static CapturedBytes runDispatcherBytes(String... args) throws Exception {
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
        return new CapturedBytes(exitCode, output.toByteArray(), error.toByteArray());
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

    record CapturedBytes(int exitCode, byte[] stdout, byte[] stderr) {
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
