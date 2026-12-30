package mind8dispacher;

import java.io.IOException;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.concurrent.TimeUnit;

public final class ReferenceComparisonTests {
    private static final ReferenceCase[] CASES = {
            new ReferenceCase("byte-add-wrap", 1, "ebe686bab06daa5bd7393004da6691174971b4445810eccbcf8ba2e021258c0a", new int[] {
                    0x0036, 0, 0, 0x00a0, 255, 0x005a, 0x00a0, 2, 0x0085, 0x0045, 0x0014 }),
            new ReferenceCase("long-add-carry", 3, "1e28fad97e859015c6250fb68341b5de0c486d267ec8b6821226114631170c41", new int[] {
                    0x0036, 0, 0, 0x00a1, 0xffff, 0x00a0, 0, 0x00bf, 0x005d,
                    0x00a0, 2, 0x00a0, 1, 0x00bf, 0x0088, 0x0048, 0x00be, 0x0107, 0x0014 }),
            new ReferenceCase("word-store-load-high", 7, "92dac2d45d3934ba4831185a3edbd9e0a59cd7f969a06365d3c72e118c3d4dc4", new int[] {
                    0x00a0, 0x1234, 0x0038, 4, 0, 7, 0, 0x0093,
                    0x0038, 4, 0, 7, 0, 0x0090, 0x00be, 0x0014 }),
            new ReferenceCase("copy-overlap", 22, "54b3bb018346a79c6adc33ce295f40dbcb2ee9236bc6ae3e6dc1c46a53e4bc05", new int[] {
                    0x00a0, 11, 0x0063, 0, 0, 0x00a0, 22, 0x0063, 1, 0,
                    0x00a0, 33, 0x0063, 2, 0, 0x0038, 0, 0, 3, 0,
                    0x0038, 1, 0, 3, 0, 0x0060, 0x004c, 2, 0, 0x0014 }),
            new ReferenceCase("copy-remaining-length", 1, "22481923d57f379c4a3a0e0bb12d8a6a1f554bf9331566cec294a81548a117bf", new int[] {
                    0x0038, 0, 0, 3, 0, 0x0038, 4, 0, 4, 0, 0x0062,
                    0x0122, 0x00be, 0x0014 }),
            new ReferenceCase("double-add", 1, "d57180c4666f029a1b504839929ee05cbac696022da06ac6a778452e2469189b", new int[] {
                    0x00a2, 0, 0x3ff8, 0x0065, 4, 0,
                    0x00a2, 0, 0x4002, 0x0065, 12, 0, 0x0036, 0, 0, 0x0050, 8, 0,
                    0x0089, 0x004e, 4, 0, 0x00a2, 0, 0x400e, 0x0114, 0x0014 }),
            new ReferenceCase("quad-literal-fraction", 1, "c7260012dc6a6ee413c5754909dcf0f3f38219a1cfc9ffb964351df19bd6062a", new int[] {
                    0x00a3, 0x5678, 0x1234, 0x2468, 0x1357, 0x00be, 0x0123,
                    0x00a2, 0x5678, 0x1234, 0x0114, 0x0014 }),
            new ReferenceCase("quad-literal-integer", 1, "634f5690b35c6ba835a025503d5fa27f12a316b4fc083b56d3c7c92b6f25f73a", new int[] {
                    0x00a3, 0x5678, 0x1234, 0x2468, 0x1357, 0x00be, 0x0122,
                    0x00a2, 0x2468, 0x1357, 0x0114, 0x0014 }),
            new ReferenceCase("odd-literal-length", 3, "0b2ff9f137c018acc98e0ee7c489d6ca00960df41d933a0978bf75a14b8a4065", new int[] {
                    0x00a4, 3, 0x4241, 0x0043, 0x00be, 0x0014 }),
            new ReferenceCase("odd-literal-content", 65, "bddf53d8cffc0968762dc9c57523cd124c894a6d7712786ff1508a81b2b8aedc", new int[] {
                    0x00a4, 3, 0x4241, 0x0043, 0x008f, 0x00be, 0x0122, 0x0014 }),
            constantArrayCase(0x00df, 1, "0a09d8aff4a14fb5e68000e1df1c412f140c640d0f0ad5904bbe453e07b9c222"),
            constantArrayCase(0x00df, 2, "82599116dbc460e23f7c1f7471fb40f107ffd65758be141a244a2849ccc67b4a"),
            constantArrayCase(0x00e0, 1, "f76b8543f90bdcf9dc9b527b3473201229319dc03fdc5e16456687cca0333298"),
            constantArrayCase(0x00e0, 2, "46ab69fa33784ed06c04ce2e616641dd275edcec32ac675db7a429f0c1f0a96e"),
            constantArrayCase(0x00e1, 1, "14dc74ce6ed7972480de948fb7c558c5057b6d0db0e50e84b3eb52ce9f92583e"),
            constantArrayCase(0x00e1, 2, "bcaf76702b0ad8e761b54e878627450dc4359f852fdf67b74f38c16575f53cc5"),
            constantArrayCase(0x00e2, 1, "b143510b241a9087cc705749dc85ce42c4fc7f79bb46d14c188d47030e8d63c1"),
            constantArrayCase(0x00e2, 2, "c66658944dacd84d9df698c44d4a77c9b04ac127d4fd1509780b126574138f8e"),
            constantArrayCase(0x00e3, 1, "3039545440fd5fd9e46b825806ae62ce4ba5cd597aff57a4c5061500d88d8a64"),
            constantArrayCase(0x00e3, 2, "05b37143dd059ee2d9fffdf1d528668e3e255b467a207088d1510ae189033832"),
            new ReferenceCase("temp-data", 33, "dc32fdcefeadb819e7edacef1d88030f7ce1d8c8f8841793cb57e3c4dc335363", new int[] {
                    0x00a0, 33, 0x0063, 3, 0, 0x0038, 0, 0, 10, 0, 0x00e8, 3, 0, 0x0045, 0x0014 }),
            new ReferenceCase("temp-record-size", 4, "801a1b76e404b876fdcde4ec75d028eb82582c93b862288b0dc5ba51a1dd11ce", new int[] {
                    0x00a0, 33, 0x0063, 3, 0, 0x0038, 0, 0, 10, 0, 0x00e9, 3, 0, 4, 0, 0x00be, 0x0014 }),
            new ReferenceCase("temp-record-value", 33, "459f760e1f53c4667d32aeb9b0e5d127e2eb6b161d93361200befb4b7d6af7fd", new int[] {
                    0x00a0, 33, 0x0063, 3, 0, 0x0038, 0, 0, 10, 0, 0x00e9, 3, 0, 4, 0,
                    0x008f, 0x00be, 0x0122, 0x0014 }),
            new ReferenceCase("temp-mcode", 66, "9c09b564104e6275cf924457f6839c9886712c4611f03d69e4756db5687e429c", new int[] {
                    0x00a4, 3, 0x4241, 0x0043, 0x00e8, 1, 0, 0x0045, 0x0014 }),
            new ReferenceCase("temp-local", 33, "a86fad64d477ad300a1254410807f9bc6cf86cdbcfea30c47c2502e0b1dbe677", new int[] {
                    0x001c, 0x00a0, 33, 0x0069, 3, 0x0043, 0, 10, 0x00e8, 3, 0, 0x0045, 0x0014 })
    };

    private ReferenceComparisonTests() {
    }

    private static ReferenceCase constantArrayCase(int opcode, int index, String hash) {
        int[] tail = opcode == 0x00e3 ? new int[] { 0x004b, 0x008f, 0x00be, 0x0122, 0x0014 }
                : new int[] { 0x0045, 0x0014 };
        int[] instructions = RegressionTests.constantArrayFixture(opcode, index, new int[] { 0x0100, 0 }, tail);
        return new ReferenceCase(String.format("constant-%04x-%d", opcode, index), index == 1 ? 33 : 77,
                hash, instructions);
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 1) {
            throw new IllegalArgumentException("Specify the path to the C reference executable");
        }
        Path reference = Path.of(args[0]).toAbsolutePath().normalize();
        if (!Files.isRegularFile(reference)) {
            throw new IOException("C reference executable not found: " + reference);
        }
        if (ByteOrder.nativeOrder() != ByteOrder.LITTLE_ENDIAN) {
            throw new IllegalStateException("These C reference fixtures require a little-endian host");
        }
        System.out.println("C executable SHA-256: " + sha256(Files.readAllBytes(reference)));
        Path directory = Files.createTempDirectory("mind8-reference-comparison-");
        Path fixture = directory.resolve("case.mco");
        Path stdout = directory.resolve("stdout");
        Path stderr = directory.resolve("stderr");
        try {
            Path java = Path.of(System.getProperty("java.home"), "bin",
                    System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java");
            for (ReferenceCase test : CASES) {
                byte[] mco = RegressionTests.createMcoWithLoc(ByteOrder.LITTLE_ENDIAN, 0x70, test.instructions());
                String hash = sha256(mco);
                if (!test.sha256().equals(hash)) {
                    throw new AssertionError(test.name() + ": MCO hash mismatch, expected " + test.sha256()
                            + ", actual " + hash);
                }
                Files.write(fixture, mco);
                ProcessResult expected = runProcess(stdout, stderr, reference.toString(), fixture.toString());
                ProcessResult actual = runProcess(stdout, stderr, java.toString(), "-XX:ActiveProcessorCount=2",
                        "-Xmx128m", "-cp", System.getProperty("java.class.path"), "mind8dispacher.Main",
                        fixture.toString());
                if (expected.exitCode() != test.exitCode() || actual.exitCode() != test.exitCode()
                        || expected.stdout().length != 0 || expected.stderr().length != 0
                        || !Arrays.equals(expected.stdout(), actual.stdout())
                        || !Arrays.equals(expected.stderr(), actual.stderr())) {
                    throw new AssertionError(test.name() + ": expected exit " + test.exitCode() + ", C exit "
                            + expected.exitCode() + ", Java exit " + actual.exitCode()
                            + ", stdout mismatch " + Arrays.mismatch(expected.stdout(), actual.stdout())
                            + ", stderr mismatch " + Arrays.mismatch(expected.stderr(), actual.stderr())
                            + ", C stderr hex " + HexFormat.of().formatHex(expected.stderr())
                            + ", Java stderr hex " + HexFormat.of().formatHex(actual.stderr()));
                }
                System.out.println("PASS " + test.name() + " MCO SHA-256 " + hash);
            }
            System.out.println(CASES.length + "/" + CASES.length + " C/Java cases passed");
        } finally {
            Files.deleteIfExists(fixture);
            Files.deleteIfExists(stdout);
            Files.deleteIfExists(stderr);
            Files.delete(directory);
        }
    }

    private static ProcessResult runProcess(Path stdout, Path stderr, String... command) throws Exception {
        Process process = new ProcessBuilder(command).redirectOutput(stdout.toFile())
                .redirectError(stderr.toFile()).start();
        if (!process.waitFor(30, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            process.waitFor();
            throw new IOException("Process timed out after 30 seconds: " + command[0]);
        }
        return new ProcessResult(process.exitValue(), Files.readAllBytes(stdout), Files.readAllBytes(stderr));
    }

    private static String sha256(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    private record ReferenceCase(String name, int exitCode, String sha256, int[] instructions) {
    }

    private record ProcessResult(int exitCode, byte[] stdout, byte[] stderr) {
    }
}
