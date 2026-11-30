package local.enterconfirm;

import android.icu.text.AlphabeticIndex;
import android.icu.text.Collator;
import android.icu.util.ULocale;

import java.util.Comparator;

final class AppOrder {
    private static final ULocale PINYIN = ULocale.forLanguageTag("zh-u-co-pinyin");
    private static final AlphabeticIndex.ImmutableIndex<Void> INDEX =
            new AlphabeticIndex<Void>(PINYIN).addLabels(ULocale.ENGLISH).buildImmutableIndex();

    private AppOrder() {}

    // 用系统 ICU 处理汉字和拉丁字母，其余开头统一归到末尾的 #。
    static char section(String label) {
        int offset = 0;
        while (offset < label.length()) {
            int first = label.codePointAt(offset);
            if (!Character.isWhitespace(first) && !Character.isSpaceChar(first)) {
                Character.UnicodeScript script = Character.UnicodeScript.of(first);
                if (script == Character.UnicodeScript.HAN || script == Character.UnicodeScript.LATIN) {
                    String name = label.substring(offset);
                    String bucket = INDEX.getBucket(INDEX.getBucketIndex(name)).getLabel();
                    if (bucket.length() == 1 && bucket.charAt(0) >= 'A' && bucket.charAt(0) <= 'Z') {
                        return bucket.charAt(0);
                    }
                }
                break;
            }
            offset += Character.charCount(first);
        }
        return '#';
    }

    static Comparator<AppCatalog.App> comparator() {
        Collator collator = Collator.getInstance(PINYIN);
        return Comparator.comparingInt((AppCatalog.App app) -> app.section() == '#' ? 'Z' + 1
                        : app.section())
                .thenComparing(AppCatalog.App::label, collator)
                .thenComparing(AppCatalog.App::packageName);
    }
}
