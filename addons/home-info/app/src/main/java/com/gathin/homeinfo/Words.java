package com.gathin.homeinfo;

import java.time.LocalDate;

/** A word of Arabic a day: the word, how to say it, and its meaning in English and Urdu. Offline, one per day. */
final class Words {
    /** {Arabic, transliteration, English, Urdu}. */
    static final String[][] LIST = {
            {"صَبْر", "sabr", "Patience", "صبر"},
            {"شُكْر", "shukr", "Gratitude", "شکر"},
            {"كِتَاب", "kitāb", "Book", "کتاب"},
            {"عِلْم", "ʿilm", "Knowledge", "علم"},
            {"قَلْب", "qalb", "Heart", "دل"},
            {"سَلَام", "salām", "Peace", "سلامتی"},
            {"نُور", "nūr", "Light", "روشنی"},
            {"رَحْمَة", "raḥma", "Mercy", "رحمت"},
            {"مَاء", "māʾ", "Water", "پانی"},
            {"بَيْت", "bayt", "House", "گھر"},
            {"شَمْس", "shams", "Sun", "سورج"},
            {"قَمَر", "qamar", "Moon", "چاند"},
            {"صَدِيق", "ṣadīq", "Friend", "دوست"},
            {"أُمّ", "umm", "Mother", "ماں"},
            {"أَب", "ab", "Father", "باپ"},
            {"جَنَّة", "janna", "Paradise, garden", "جنت"},
            {"دُعَاء", "duʿāʾ", "Supplication", "دعا"},
            {"صَلَاة", "ṣalāh", "Prayer", "نماز"},
            {"صِدْق", "ṣidq", "Truthfulness", "سچائی"},
            {"أَمَانَة", "amāna", "Trust", "امانت"},
            {"حُبّ", "ḥubb", "Love", "محبت"},
            {"سَمَاء", "samāʾ", "Sky", "آسمان"},
            {"أَرْض", "arḍ", "Earth, land", "زمین"},
            {"طَعَام", "ṭaʿām", "Food", "کھانا"},
            {"يَوْم", "yawm", "Day", "دن"},
            {"لَيْل", "layl", "Night", "رات"},
            {"طَرِيق", "ṭarīq", "Path, road", "راستہ"},
            {"قَلَم", "qalam", "Pen", "قلم"},
            {"عَمَل", "ʿamal", "Deed, work", "عمل"},
            {"نِيَّة", "niyya", "Intention", "نیت"},
            {"تَوْبَة", "tawba", "Repentance", "توبہ"},
            {"بَرَكَة", "baraka", "Blessing", "برکت"},
            {"حِكْمَة", "ḥikma", "Wisdom", "حکمت"},
            {"عَدْل", "ʿadl", "Justice", "انصاف"},
            {"كَرِيم", "karīm", "Generous", "سخی"},
            {"جَمِيل", "jamīl", "Beautiful", "خوبصورت"},
            {"سَعِيد", "saʿīd", "Happy", "خوش"},
            {"شُكْرًا", "shukran", "Thank you", "شکریہ"},
            {"مَسْجِد", "masjid", "Mosque", "مسجد"},
            {"مَدْرَسَة", "madrasa", "School", "مدرسہ"},
            {"أَخ", "akh", "Brother", "بھائی"},
            {"أُخْت", "ukht", "Sister", "بہن"},
            {"وَقْت", "waqt", "Time", "وقت"},
            {"بَحْر", "baḥr", "Sea", "سمندر"},
            {"جَبَل", "jabal", "Mountain", "پہاڑ"},
    };

    /** Words from the Quran: {Arabic, transliteration, English, Urdu, surah:ayah where it appears}. */
    static final String[][] QURAN = {
            {"ٱلْحَمْدُ", "al-ḥamd", "All praise", "تمام تعریف", "1:2"},
            {"رَبّ", "rabb", "Lord, Sustainer", "پروردگار", "1:2"},
            {"ٱلرَّحْمَٰن", "ar-Raḥmān", "The Most Merciful", "نہایت مہربان", "1:3"},
            {"يَوْمِ ٱلدِّين", "yawm ad-dīn", "Day of Judgement", "روزِ جزا", "1:4"},
            {"نَعْبُدُ", "naʿbudu", "We worship", "ہم عبادت کرتے ہیں", "1:5"},
            {"نَسْتَعِينُ", "nastaʿīn", "We seek help", "ہم مدد مانگتے ہیں", "1:5"},
            {"ٱلصِّرَٰط", "aṣ-ṣirāṭ", "The path", "راستہ", "1:6"},
            {"ٱلْمُسْتَقِيم", "al-mustaqīm", "The straight", "سیدھا", "1:6"},
            {"أَحَد", "aḥad", "One", "ایک", "112:1"},
            {"ٱلصَّمَد", "aṣ-ṣamad", "The Eternal Refuge", "بے نیاز", "112:2"},
            {"ٱلْفَلَق", "al-falaq", "The daybreak", "صبح", "113:1"},
            {"ٱلنَّاس", "an-nās", "Mankind", "انسان", "114:1"},
            {"ٱلْكَوْثَر", "al-kawthar", "Abundance", "خیرِ کثیر", "108:1"},
            {"ٱلْعَصْر", "al-ʿaṣr", "Time", "زمانہ", "103:1"},
            {"خُسْر", "khusr", "Loss", "خسارہ", "103:2"},
            {"ٱلصَّبْر", "aṣ-ṣabr", "Patience", "صبر", "103:3"},
            {"ٱلْحَقّ", "al-ḥaqq", "The truth", "حق", "103:3"},
            {"ٱقْرَأْ", "iqraʾ", "Read, recite", "پڑھو", "96:1"},
            {"ٱلْقَلَم", "al-qalam", "The pen", "قلم", "96:4"},
            {"ٱلْقَدْر", "al-qadr", "Decree, power", "قدر", "97:1"},
            {"سَلَٰم", "salām", "Peace", "سلامتی", "97:5"},
            {"ٱلْفَجْر", "al-fajr", "The dawn", "فجر", "97:5"},
            {"نَصْر", "naṣr", "Help, victory", "مدد", "110:1"},
            {"ٱلْفَتْح", "al-fatḥ", "The opening, victory", "فتح", "110:1"},
            {"تَوَّاب", "tawwāb", "Accepting of repentance", "توبہ قبول کرنے والا", "110:3"},
            {"ٱلتِّين", "at-tīn", "The fig", "انجیر", "95:1"},
            {"ٱلزَّيْتُون", "az-zaytūn", "The olive", "زیتون", "95:1"},
            {"ٱلضُّحَىٰ", "aḍ-ḍuḥā", "The morning brightness", "چاشت", "93:1"},
            {"يُسْر", "yusr", "Ease", "آسانی", "94:5"},
            {"ٱلْعُسْر", "al-ʿusr", "Hardship", "تنگی", "94:5"},
            {"ٱلشَّمْس", "ash-shams", "The sun", "سورج", "91:1"},
            {"ٱلْقَمَر", "al-qamar", "The moon", "چاند", "91:2"},
    };

    private Words() {
    }

    /** "Quran word: ⁨ٱلصَّبْر⁩ (aṣ-ṣabr) = Patience  ·  Urdu: ⁨صبر⁩  ·  103:3". */
    static String quranToday() {
        String[] w = QURAN[(int) (LocalDate.now().toEpochDay() % QURAN.length)];
        return "Quran word: \u2068" + w[0] + "\u2069 (" + w[1] + ") = " + w[2] + "  \u00B7  Urdu: \u2068" + w[3]
                + "\u2069  \u00B7  " + w[4];
    }

    /** "Arabic word: صَبْر (sabr) = Patience · Urdu: صبر", each script in its own direction isolate. */
    static String today() {
        String[] w = LIST[(int) (LocalDate.now().toEpochDay() % LIST.length)];
        return "Arabic word: ⁨" + w[0] + "⁩ (" + w[1] + ") = " + w[2] + "  ·  Urdu: ⁨" + w[3] + "⁩";
    }
}
