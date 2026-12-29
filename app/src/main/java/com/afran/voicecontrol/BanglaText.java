package com.afran.voicecontrol;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Converts Aira's Banglish replies into Bangla script so the neural
 * Bangla voice pronounces them properly. Common words use a dictionary;
 * anything else falls back to phonetic rules.
 */
public class BanglaText {

    private static final Map<String, String> WORDS = new HashMap<>();

    static {
        String[][] pairs = {
                {"ami", "আমি"}, {"aira", "আইরা"}, {"tumi", "তুমি"}, {"tomar", "তোমার"},
                {"tomake", "তোমাকে"}, {"kemon", "কেমন"}, {"acho", "আছো"}, {"achi", "আছি"},
                {"bhalo", "ভালো"}, {"valo", "ভালো"}, {"dhonnobad", "ধন্যবাদ"},
                {"assalamu", "আসসালামু"}, {"alaikum", "আলাইকুম"}, {"hello", "হ্যালো"},
                {"ha", "হ্যাঁ"}, {"haa", "হ্যাঁ"}, {"na", "না"}, {"bolo", "বলো"},
                {"bolte", "বলতে"}, {"koro", "করো"}, {"korbo", "করবো"}, {"korlam", "করলাম"},
                {"kholo", "খোলো"}, {"khullam", "খুললাম"}, {"khule", "খুলে"},
                {"dao", "দাও"}, {"dilam", "দিলাম"}, {"dibo", "দিবো"}, {"de", "দে"},
                {"pathao", "পাঠাও"}, {"pathalam", "পাঠালাম"}, {"pathabo", "পাঠাবো"},
                {"call", "কল"}, {"message", "মেসেজ"}, {"sms", "এসএমএস"},
                {"email", "ইমেইল"}, {"whatsapp", "হোয়াটসঅ্যাপ"}, {"youtube", "ইউটিউব"},
                {"torch", "টর্চ"}, {"on", "অন"}, {"off", "অফ"}, {"volume", "ভলিউম"},
                {"baraw", "বাড়াও"}, {"baralam", "বাড়ালাম"}, {"komaw", "কমাও"},
                {"komalam", "কমালাম"}, {"brightness", "ব্রাইটনেস"}, {"mute", "মিউট"},
                {"home", "হোম"}, {"back", "ব্যাক"}, {"recent", "রিসেন্ট"},
                {"apps", "অ্যাপস"}, {"app", "অ্যাপ"}, {"scroll", "স্ক্রল"},
                {"down", "ডাউন"}, {"up", "আপ"}, {"screenshot", "স্ক্রিনশট"},
                {"phone", "ফোন"}, {"lock", "লক"}, {"notification", "নোটিফিকেশন"},
                {"camera", "ক্যামেরা"}, {"wifi", "ওয়াইফাই"}, {"bluetooth", "ব্লুটুথ"},
                {"settings", "সেটিংস"}, {"search", "সার্চ"}, {"google", "গুগল"},
                {"alarm", "অ্যালার্ম"}, {"timer", "টাইমার"}, {"minute", "মিনিট"},
                {"second", "সেকেন্ড"}, {"hour", "ঘণ্টা"}, {"sokal", "সকাল"},
                {"dupur", "দুপুর"}, {"bikel", "বিকেল"}, {"sandha", "সন্ধ্যা"},
                {"rat", "রাত"}, {"ajke", "আজকে"}, {"kalke", "কালকে"},
                {"ekhon", "এখন"}, {"koyta", "কয়টা"}, {"baje", "বাজে"},
                {"mone", "মনে"}, {"rakho", "রাখো"}, {"rekhe", "রেখে"},
                {"ache", "আছে"}, {"nai", "নাই"}, {"ki", "কি"}, {"ke", "কে"},
                {"konta", "কোনটা"}, {"prothom", "প্রথম"}, {"dwitiyo", "দ্বিতীয়"},
                {"tritiyo", "তৃতীয়"}, {"ta", "টা"}, {"e", "এ"}, {"te", "তে"},
                {"er", "এর"}, {"jonno", "জন্য"}, {"age", "আগে"}, {"pore", "পরে"},
                {"abar", "আবার"}, {"try", "ট্রাই"}, {"sorry", "সরি"},
                {"bujhte", "বুঝতে"}, {"parlam", "পারলাম"}, {"parbo", "পারবো"},
                {"parini", "পারিনি"}, {"bujhlam", "বুঝলাম"}, {"shuno", "শুনো"},
                {"shunchi", "শুনছি"}, {"bolchi", "বলছি"}, {"thamo", "থামো"},
                {"theme", "থেমে"}, {"gelam", "গেলাম"}, {"ashchi", "আসছি"},
                {"ashtesi", "আসতেছি"}, {"jabo", "যাবো"}, {"jao", "যাও"},
                {"gan", "গান"}, {"chalao", "চালাও"}, {"bondho", "বন্ধ"},
                {"porer", "পরের"}, {"ager", "আগের"}, {"likho", "লিখো"},
                {"likhlam", "লিখলাম"}, {"muche", "মুছে"}, {"permission", "পারমিশন"},
                {"check", "চেক"}, {"memory", "মেমোরি"}, {"sob", "সব"},
                {"bhule", "ভুলে"}, {"gelo", "গেলো"}, {"thik", "ঠিক"},
                {"batil", "বাতিল"}, {"cancel", "ক্যানসেল"}, {"ok", "ওকে"},
                {"yes", "ইয়েস"}, {"no", "নো"}, {"bye", "বাই"},
                {"kaj", "কাজ"}, {"holo", "হলো"}, {"hobe", "হবে"}, {"hocche", "হচ্ছে"},
                {"dorkar", "দরকার"}, {"lagbe", "লাগবে"}, {"chai", "চাই"},
                {"chaile", "চাইলে"}, {"dekho", "দেখো"}, {"dekhi", "দেখি"},
                {"nam", "নাম"}, {"basha", "বাসা"}, {"dhaka", "ঢাকা"},
                {"bondhu", "বন্ধু"}, {"bhai", "ভাই"}, {"apu", "আপু"},
                {"ma", "মা"}, {"baba", "বাবা"}, {"internet", "ইন্টারনেট"},
                {"key", "কী"}, {"api", "এপিআই"}, {"brain", "ব্রেইন"},
                {"voice", "ভয়েস"}, {"mode", "মোড"}, {"floating", "ফ্লোটিং"},
                {"button", "বাটন"}, {"mic", "মাইক"}, {"accessibility", "অ্যাক্সেসিবিলিটি"},
                {"contacts", "কন্টাক্টস"}, {"contact", "কন্টাক্ট"},
                {"khuje", "খুঁজে"}, {"pelam", "পেলাম"}, {"paini", "পাইনি"},
                {"ekadhik", "একাধিক"}, {"match", "ম্যাচ"}, {"number", "নম্বর"},
                {"diye", "দিয়ে"}, {"jemon", "যেমন"}, {"evabe", "এভাবে"},
                {"kintu", "কিন্তু"}, {"ar", "আর"}, {"ba", "বা"}, {"o", "ও"},
                {"to", "তো"}, {"naile", "নাইলে"}, {"tahole", "তাহলে"},
                {"jodi", "যদি"}, {"karon", "কারণ"}, {"mane", "মানে"},
                {"proshno", "প্রশ্ন"}, {"uttor", "উত্তর"}, {"jiggash", "জিজ্ঞাস"},
                {"korbe", "করবে"}, {"korte", "করতে"}, {"kortesi", "করতেছি"},
                {"bhabche", "ভাবছে"}, {"bhabchi", "ভাবছি"}, {"ready", "রেডি"},
                {"test", "টেস্ট"}, {"lagche", "লাগছে"}, {"shune", "শুনে"},
                {"shunbe", "শুনবে"}, {"daklei", "ডাকলেই"}, {"charai", "ছাড়াই"},
                {"battery", "ব্যাটারি"}, {"beshi", "বেশি"}, {"khabe", "খাবে"},
                {"kom", "কম"}, {"boro", "বড়"}, {"choto", "ছোট"},
                {"notun", "নতুন"}, {"purano", "পুরানো"}, {"shuru", "শুরু"},
                {"sesh", "শেষ"}, {"majhe", "মাঝে"}, {"upor", "উপর"},
                {"niche", "নিচে"}, {"bhitore", "ভিতরে"}, {"baire", "বাইরে"},
                {"dan", "ডান"}, {"bam", "বাম"}, {"shamne", "সামনে"},
                {"pichone", "পিছনে"}, {"kache", "কাছে"}, {"dure", "দূরে"},
                {"aj", "আজ"}, {"kal", "কাল"}, {"gotokal", "গতকাল"},
                {"shoptaho", "সপ্তাহ"}, {"mash", "মাস"}, {"bochor", "বছর"},
                {"din", "দিন"}, {"shomoy", "সময়"}, {"taka", "টাকা"},
                {"khabar", "খাবার"}, {"pani", "পানি"}, {"cha", "চা"},
                {"bhat", "ভাত"}, {"ghum", "ঘুম"}, {"kajta", "কাজটা"},
                {"jinish", "জিনিস"}, {"kotha", "কথা"}, {"manush", "মানুষ"},
                {"meye", "মেয়ে"}, {"chele", "ছেলে"}, {"shundor", "সুন্দর"},
                {"kharap", "খারাপ"}, {"bhalobashi", "ভালোবাসি"},
                {"miss", "মিস"}, {"kori", "করি"}, {"kore", "করে"},
                {"koren", "করেন"}, {"korun", "করুন"}, {"bolun", "বলুন"},
                {"bolen", "বলেন"}, {"ashun", "আসুন"}, {"jan", "যান"},
                {"hyan", "হ্যাঁ"}, {"accha", "আচ্ছা"}, {"thak", "থাক"},
                {"rakhlam", "রাখলাম"}, {"rekhechi", "রেখেছি"},
                {"niloy", "নিলয়"}, {"afran", "আফরান"}, {"rahim", "রহিম"},
        };
        for (String[] p : pairs) WORDS.put(p[0], p[1]);
    }

    public static String toBangla(String text) {
        if (text == null) return "";
        // Mixed script handled per-word below.

        StringBuilder out = new StringBuilder();
        for (String token : text.split("(?<=\\s)|(?=\\s)")) {
            if (token.trim().isEmpty()) {
                out.append(token);
                continue;
            }
            // Split punctuation from the word
            int start = 0;
            int end = token.length();
            while (start < end && !Character.isLetterOrDigit(token.charAt(start))) start++;
            while (end > start && !Character.isLetterOrDigit(token.charAt(end - 1))) end--;
            out.append(token, 0, start);
            String word = token.substring(start, end);
            out.append(convertWord(word));
            out.append(token.substring(end));
        }
        return out.toString();
    }

    private static String convertWord(String word) {
        if (word.isEmpty()) return word;
        for (int i = 0; i < word.length(); i++) {
            char c = word.charAt(i);
            if (c >= '\u0980' && c <= '\u09FF') return word; // already Bangla
        }
        String lower = word.toLowerCase(Locale.ROOT);
        String known = WORDS.get(lower);
        if (known != null) return known;
        if (lower.matches("[0-9]+")) return toBanglaDigits(lower);
        // Phonetic fallback
        String s = lower;
        s = s.replace("kh", "খ").replace("gh", "ঘ").replace("ch", "চ")
                .replace("jh", "ঝ").replace("th", "থ").replace("dh", "ধ")
                .replace("ph", "ফ").replace("bh", "ভ").replace("sh", "শ")
                .replace("ng", "ং").replace("aa", "আ").replace("ee", "ই")
                .replace("oo", "উ").replace("ai", "আই").replace("au", "আউ")
                .replace("a", "আ").replace("b", "ব").replace("c", "ক")
                .replace("d", "দ").replace("e", "এ").replace("f", "ফ")
                .replace("g", "গ").replace("h", "হ").replace("i", "ই")
                .replace("j", "জ").replace("k", "ক").replace("l", "ল")
                .replace("m", "ম").replace("n", "ন").replace("o", "ও")
                .replace("p", "প").replace("q", "ক").replace("r", "র")
                .replace("s", "স").replace("t", "ট").replace("u", "উ")
                .replace("v", "ভ").replace("w", "ও").replace("x", "ক্স")
                .replace("y", "য়").replace("z", "জ");
        return s;
    }

    private static String toBanglaDigits(String digits) {
        StringBuilder sb = new StringBuilder();
        for (char c : digits.toCharArray()) {
            sb.append((char) ('\u09E6' + (c - '0')));
        }
        return sb.toString();
    }
}
