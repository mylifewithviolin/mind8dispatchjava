package mind8dispacher;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

public final class FunctionAudit {
    static final Path DEFAULT_OUTPUT = Path.of("docs", "Mind8ディスパッチャJava互換実装の中間コード対応表.md");

    private FunctionAudit() {
    }

    public static void main(String[] args) throws IOException {
        if (args.length != 0) {
            throw new IllegalArgumentException("FunctionAudit takes no arguments");
        }
        Files.writeString(DEFAULT_OUTPUT, render(), StandardCharsets.UTF_8);
        System.out.println("Wrote " + DEFAULT_OUTPUT);
    }

    static String render() throws IOException {
        List<CFunctionTable.CEntry> entries = RegressionTests.readCFunctionTable();
        List<CFunctionTable.Difference> differences = new Dispatcher().compareCFunctions(entries);
        if (entries.size() != CFunctionTable.TABLE_SIZE || differences.size() != CFunctionTable.TABLE_SIZE) {
            throw new IOException("Function table must contain exactly " + CFunctionTable.TABLE_SIZE + " entries");
        }
        StringBuilder output = new StringBuilder();
        output.append("# Mind8 Java中間コード対応表\n\n")
                .append("生成元: `tests/fixtures/c_words.tbl` とJava登録表。")
                .append("分類は番号範囲に基づく大分類であり、個別の意味や対象範囲の確定を示さない。\n\n")
                .append("意味検証欄は完全なスタック・メモリー・副作用の検証が未完了であることを示す。")
                .append("一部の合成MCO比較結果は完了レポートを参照すること。\n\n")
                .append("| 番号 | C関数 | Java登録名 | 登録 | 大分類 | 意味検証 |\n")
                .append("| --- | --- | --- | --- | --- | --- |\n");
        for (CFunctionTable.Difference difference : differences) {
            String registration = switch (difference.comparison()) {
                case MATCH -> "REGISTERED";
                case INTENTIONAL_ALIAS -> "ALIAS";
                case C_ONLY -> "UNREGISTERED";
                case JAVA_ONLY -> "JAVA_ONLY";
                case NAME_MISMATCH -> "NAME_MISMATCH";
            };
            output.append(String.format("| 0x%04X | %s | %s | %s | %s | 未完了 |\n",
                    difference.number(), nameOrDash(difference.cName()), nameOrDash(difference.javaName()),
                    registration, category(difference.number())));
        }
        return output.toString();
    }

    private static String nameOrDash(String name) {
        return name == null ? "-" : name;
    }

    private static String category(int number) {
        if (number <= 0x002f) return "制御・フレーム";
        if (number <= 0x0094) return "アドレス・変数・メモリー";
        if (number <= 0x00b8) return "定数・即値・スタック";
        if (number <= 0x00bd) return "数値変換";
        if (number <= 0x00bf) return "文字列情報";
        if (number <= 0x00d2) return "表示・診断";
        if (number <= 0x00eb) return "配列・構造体";
        if (number <= 0x00fc) return "分岐・ループ";
        if (number <= 0x0140) return "整数・論理・スタック";
        if (number <= 0x015e) return "浮動小数点・数学";
        if (number <= 0x0260) return "文字列・文字";
        if (number <= 0x02a3) return "OS・ファイル・プロセス";
        if (number <= 0x02b5) return "ソケット";
        if (number <= 0x02ee) return "DLL・Windows API";
        if (number == 0x02ef) return "浮動小数点・数学";
        return "要調査";
    }
}
