package dev.dimension.flare.data.translation

import kotlin.math.sqrt

internal actual fun detectPlatformLanguage(
    cleanedText: String,
    script: TextScript,
): String? =
    when (script) {
        TextScript.Latin -> detectLatinLanguage(cleanedText)
        else -> detectByScript(cleanedText, script)
    }

private const val MIN_LATIN_SCORE = 3.0
private const val MIN_LATIN_MARGIN = 1.2

private data class LatinProfile(
    val code: String,
    val stopwords: Set<String>,
    val trigrams: Set<String>,
)

private val LATIN_PROFILES: List<LatinProfile> =
    listOf(
        LatinProfile(
            code = "en",
            stopwords =
                setOf(
                    "the", "and", "that", "have", "for", "not", "with", "you", "this", "but",
                    "his", "from", "they", "will", "would", "there", "their", "what", "about",
                    "which", "when", "make", "like", "just", "into", "your", "some", "could",
                    "them", "other", "than", "then", "now", "only", "also", "more", "very",
                    "here", "been", "were", "are", "was", "is", "it", "of", "to", "in", "on",
                    "at", "by", "as", "an", "or", "if", "my", "our", "we", "he", "she", "be",
                    "has", "had", "do", "did", "can", "all", "new", "out", "up", "so", "who",
                ),
            trigrams =
                setOf(
                    " th", "the", "he ", "ing", "ng ", " an", "and", "nd ", " to", "to ",
                    " of", "of ", " in", "is ", " is", "ed ", "er ", "ion", "tio", "on ",
                    "hat", "tha", "his", "thi", "for", "or ", "re ", "ate", "ent", "ati",
                ),
        ),
        LatinProfile(
            code = "es",
            stopwords =
                setOf(
                    "el", "la", "los", "las", "un", "una", "unos", "unas", "del", "al", "y",
                    "o", "que", "en", "es", "son", "fue", "por", "para", "con", "sin", "como",
                    "más", "pero", "sus", "les", "me", "te", "se", "nos", "yo", "tú", "él",
                    "ella", "hola", "esta", "este", "estos", "estas", "muy", "también", "hay",
                    "todo", "todos", "porque", "cuando", "donde", "entre", "sobre", "hasta",
                    "desde", "está", "están", "tiene", "tienen", "hacer", "puede", "pueden",
                    "nuevo", "nueva", "amigos", "gracias",
                ),
            trigrams =
                setOf(
                    " de", "de ", " la", "la ", " el", "el ", " qu", "que", "ue ", " en",
                    "es ", "os ", "as ", "ión", "ció", "aci", "ent", "par", "ara", "ra ",
                    "con", "est", "sta", "las", "los", "del", "una", "un ", "por", "or ",
                ),
        ),
        LatinProfile(
            code = "fr",
            stopwords =
                setOf(
                    "le", "la", "les", "un", "une", "des", "du", "au", "aux", "et", "ou",
                    "mais", "donc", "car", "ni", "que", "qui", "quoi", "dont", "où", "ce",
                    "cet", "cette", "ces", "mon", "ton", "son", "notre", "votre", "leur",
                    "je", "tu", "il", "elle", "nous", "vous", "ils", "elles", "on", "ne",
                    "pas", "plus", "pour", "par", "sur", "sous", "dans", "avec", "sans",
                    "chez", "vers", "est", "sont", "été", "être", "avoir", "tout", "tous",
                    "toute", "toutes", "bonjour", "merci", "voici", "mise", "jour", "très",
                    "bien", "aussi", "c'est", "d'un", "l'on", "nouveau", "nouvelle", "monde",
                ),
            trigrams =
                setOf(
                    " le", "le ", " de", "de ", "es ", "ent", "nt ", " la", "la ", "les",
                    " et", "et ", "ion", "tio", "on ", " un", "une", "ne ", "que", "ue ",
                    "our", "pou", "est", "st ", "re ", "ait", "des", "par", "dan", "ans",
                ),
        ),
        LatinProfile(
            code = "de",
            stopwords =
                setOf(
                    "der", "die", "das", "den", "dem", "des", "ein", "eine", "einer", "einem",
                    "einen", "eines", "und", "oder", "aber", "doch", "denn", "weil", "dass",
                    "wenn", "als", "wie", "auch", "nicht", "noch", "nur", "schon", "sehr",
                    "ist", "sind", "war", "waren", "wird", "werden", "hat", "haben", "kann",
                    "können", "mit", "von", "zu", "zum", "zur", "auf", "aus", "bei", "nach",
                    "über", "unter", "für", "durch", "ich", "du", "er", "sie", "es", "wir",
                    "ihr", "mich", "mir", "dich", "dir", "sich", "hier", "dort", "hallo",
                    "danke", "neues", "neue", "zusammen", "heute", "immer",
                ),
            trigrams =
                setOf(
                    "der", "er ", "die", "ie ", "en ", "ch ", "und", "nd ", "ein", "ich",
                    "sch", "che", "eit", "ung", "ng ", "den", "das", "as ", "ist", "st ",
                    "ver", "ber", "ge ", " di", " de", " da", " ei", "gen", "cht", "für",
                ),
        ),
        LatinProfile(
            code = "pt",
            stopwords =
                setOf(
                    "o", "a", "os", "as", "um", "uma", "uns", "umas", "do", "da", "dos", "das",
                    "ao", "aos", "na", "no", "nas", "nos", "em", "de", "por", "para", "com",
                    "sem", "que", "e", "ou", "mas", "se", "não", "sim", "como", "mais", "muito",
                    "bem", "já", "também", "este", "esta", "isso", "isto", "esse", "essa",
                    "ele", "ela", "eles", "elas", "nós", "você", "vocês", "meu", "minha",
                    "seu", "sua", "são", "está", "estão", "foi", "ser", "tem", "têm", "pode",
                    "olá", "obrigado", "obrigada", "novo", "nova", "tudo", "todos", "sobre",
                ),
            trigrams =
                setOf(
                    " de", "de ", "que", "ão ", "os ", "as ", "ent", "com", "par", "ara",
                    "est", "ção", "açã", "do ", "da ", " do", " da", " um", "uma", " na",
                    " no", "não", " nã", "es ", "em ", "por", "or ", "to ", "ra ", "nte",
                ),
        ),
        LatinProfile(
            code = "it",
            stopwords =
                setOf(
                    "il", "lo", "la", "i", "gli", "le", "un", "uno", "una", "di", "del", "dello",
                    "della", "dei", "degli", "delle", "a", "al", "allo", "alla", "da", "dal",
                    "in", "nel", "nella", "con", "su", "sul", "sulla", "per", "tra", "fra",
                    "e", "o", "ma", "che", "chi", "cui", "non", "più", "come", "sono", "sei",
                    "siamo", "è", "era", "essere", "avere", "ho", "ha", "hanno", "anche",
                    "questo", "questa", "questi", "queste", "quello", "quella", "tutto",
                    "tutti", "molto", "bene", "ciao", "grazie", "nuovo", "nuova", "perché",
                ),
            trigrams =
                setOf(
                    " di", "di ", " la", "la ", " il", "il ", "che", "he ", "to ", "re ",
                    "le ", "no ", "ell", "lla", "del", "per", "er ", "con", "ent", "ion",
                    "zio", "one", "ne ", "tti", "sto", "sta", "est", " ch", " un", "una",
                ),
        ),
        LatinProfile(
            code = "nl",
            stopwords =
                setOf(
                    "de", "het", "een", "en", "van", "in", "is", "dat", "op", "te", "zijn",
                    "voor", "met", "als", "aan", "er", "maar", "om", "ook", "naar", "dan",
                    "uit", "bij", "nog", "wel", "niet", "geen", "ik", "je", "jij", "hij",
                    "zij", "we", "wij", "ze", "jullie", "dit", "die", "deze", "wat", "wie",
                    "waar", "hoe", "zo", "kan", "zal", "zou", "heb", "hebt", "heeft", "hebben",
                    "wordt", "worden", "was", "waren", "meer", "veel", "goed", "hallo",
                    "bedankt", "nieuw", "nieuwe", "over", "onder", "door", "tussen",
                ),
            trigrams =
                setOf(
                    " de", "de ", "en ", "et ", "het", "van", "an ", "een", "ee ", "ing",
                    "ij ", "ijk", "lij", "oor", "voo", "ver", "er ", "ge ", "dt ", "dat",
                    "at ", " op", "op ", " he", " va", " ee", "sch", "aan", "nie", "met",
                ),
        ),
        LatinProfile(
            code = "vi",
            stopwords =
                setOf(
                    "và", "của", "là", "có", "trong", "cho", "với", "này", "đã", "không",
                    "được", "các", "một", "những", "người", "cũng", "khi", "như", "từ",
                    "về", "nhưng", "để", "rất", "bạn", "tôi", "mình", "chúng", "anh", "em",
                    "chị", "làm", "nếu", "thì", "vào", "ra", "trên", "dưới", "nên", "vì",
                    "đang", "sẽ", "vẫn", "nhiều", "đó", "đây", "nào", "sao", "gì", "ai",
                    "xin", "chào", "cảm", "ơn", "mới", "hôm", "nay",
                ),
            trigrams =
                setOf(
                    "ng ", "nh ", "ch ", "của", " củ", "ủa ", "khô", "hôn", "ông", "ngư",
                    "ười", "nhữ", "hữn", "ữn ", "đượ", "ược", "tro", "ron", "ong", "một",
                    "này", "cho", " ch", "với", "và ", "là ", "có ", "đã ", "các", "trê",
                ),
        ),
        LatinProfile(
            code = "id",
            stopwords =
                setOf(
                    "yang", "dan", "di", "ke", "dari", "ini", "itu", "untuk", "dengan", "pada",
                    "adalah", "tidak", "akan", "juga", "bisa", "ada", "dalam", "saya", "aku",
                    "kamu", "kita", "kami", "mereka", "dia", "sudah", "belum", "karena",
                    "atau", "tapi", "tetapi", "namun", "oleh", "sebagai", "lebih", "sangat",
                    "seperti", "hanya", "masih", "dapat", "harus", "lagi", "apa", "siapa",
                    "bagaimana", "dimana", "halo", "terima", "kasih", "baru", "semua", "jadi",
                    "buat", "banyak", "baik",
                ),
            trigrams =
                setOf(
                    "ng ", "yan", "ang", "dan", "an ", " di", "di ", "kan", "men", "ber",
                    "ter", "per", "den", "eng", "nga", "gan", "ada", "dal", "ala", "lah",
                    "ini", "itu", "unt", "ntu", "tuk", "dar", "ari", "tid", "ida", "dak",
                ),
        ),
        LatinProfile(
            code = "tr",
            stopwords =
                setOf(
                    "ve", "bir", "bu", "da", "de", "için", "ile", "olarak", "gibi", "daha",
                    "çok", "en", "ne", "ama", "fakat", "ancak", "veya", "ya", "hem", "ise",
                    "olan", "oldu", "var", "yok", "ben", "sen", "biz", "siz", "onlar",
                    "şu", "bunu", "bunun", "kadar", "sonra", "önce", "şimdi", "her", "hiç",
                    "değil", "mı", "mi", "mu", "mü", "nasıl", "neden", "merhaba", "teşekkür",
                    "yeni", "güzel", "bugün", "iyi",
                ),
            trigrams =
                setOf(
                    "lar", "ler", "ar ", "er ", "bir", "ir ", "içi", "çin", "in ", "ile",
                    "le ", "ve ", " ve", " bu", "bu ", "da ", "de ", "yor", "iyo", "or ",
                    "ığı", "iği", "ını", "ini", "ara", "ere", "ola", "ol ", "çok", "dah",
                ),
        ),
        LatinProfile(
            code = "pl",
            stopwords =
                setOf(
                    "i", "w", "na", "z", "do", "nie", "się", "że", "to", "jest", "są", "był",
                    "być", "oraz", "ale", "lub", "czy", "jak", "jako", "tak", "też", "tylko",
                    "bardzo", "już", "jeszcze", "dla", "od", "po", "przez", "przy", "przed",
                    "za", "ze", "bez", "ten", "ta", "te", "tego", "tej", "tym", "który",
                    "która", "które", "wszystko", "wszyscy", "można", "będzie", "cześć",
                    "dziękuję", "nowy", "nowa", "nowe", "dzisiaj", "mam", "mamy",
                ),
            trigrams =
                setOf(
                    "ie ", "ni ", "nie", "się", "ię ", "prz", "rze", "cze", "sze", "jes",
                    "est", "st ", " na", "na ", " do", "do ", "owa", "wie", "owi", "dzi",
                    "ści", "cie", "ego", "go ", "ych", "ch ", "ami", "mi ", "ków", " z ",
                ),
        ),
        LatinProfile(
            code = "sv",
            stopwords =
                setOf(
                    "och", "i", "att", "det", "som", "en", "ett", "på", "är", "av", "för",
                    "med", "till", "den", "har", "de", "inte", "om", "men", "så", "kan",
                    "var", "vid", "från", "eller", "här", "där", "jag", "du", "han", "hon",
                    "vi", "ni", "dem", "sig", "sin", "sitt", "mina", "vara", "blir", "blev",
                    "skulle", "mycket", "mer", "alla", "allt", "bara", "när", "hur", "vad",
                    "hej", "tack", "ny", "nytt", "nya", "idag", "projekt",
                ),
            trigrams =
                setOf(
                    "och", "ch ", "att", "tt ", "det", "et ", "för", "ör ", "som", "om ",
                    "ing", "ng ", "nde", "de ", "en ", "er ", "ar ", "an ", "ill", "til",
                    "med", "ed ", "int", "nte", "har", " på", "på ", "är ", " är", " av",
                ),
        ),
        LatinProfile(
            code = "no",
            stopwords =
                setOf(
                    "og", "i", "det", "som", "en", "et", "ei", "på", "er", "av", "for",
                    "med", "til", "den", "har", "de", "ikke", "om", "men", "så", "kan",
                    "var", "ved", "fra", "eller", "her", "der", "jeg", "du", "han", "hun",
                    "vi", "dere", "dem", "seg", "sin", "sitt", "mitt", "være", "blir", "ble",
                    "skulle", "mye", "mer", "alle", "alt", "bare", "når", "hvordan", "hva",
                    "hei", "takk", "ny", "nytt", "nye", "dag", "veldig",
                ),
            trigrams =
                setOf(
                    " og", "og ", "det", "et ", "for", "or ", "som", "om ", "ikk", "kke",
                    "ke ", "til", "il ", "med", "ed ", "er ", "en ", "ing", "ng ", "het",
                    "nde", "de ", "hva", "hvo", "vor", " på", "på ", " er", " av", "fra",
                ),
        ),
        LatinProfile(
            code = "da",
            stopwords =
                setOf(
                    "og", "i", "det", "som", "en", "et", "på", "er", "af", "for", "med",
                    "til", "den", "har", "de", "ikke", "om", "men", "så", "kan", "var",
                    "ved", "fra", "eller", "her", "der", "jeg", "du", "han", "hun", "vi",
                    "jer", "dem", "sig", "sin", "sit", "være", "bliver", "blev", "skulle",
                    "meget", "mere", "alle", "alt", "bare", "når", "hvordan", "hvad",
                    "hej", "tak", "ny", "nyt", "nye", "dag", "også", "noget",
                ),
            trigrams =
                setOf(
                    " og", "og ", "det", "et ", "for", "or ", "som", "om ", "ikk", "kke",
                    "ke ", "til", "il ", "med", "ed ", "er ", "en ", "ing", "ng ", " af",
                    "af ", "hva", "vad", "ogs", "gså", "så ", " på", "på ", "ede", "de ",
                ),
        ),
        LatinProfile(
            code = "fi",
            stopwords =
                setOf(
                    "ja", "on", "ei", "se", "että", "hän", "mutta", "niin", "oli", "ovat",
                    "kun", "vain", "myös", "tai", "sen", "tämä", "nämä", "tuo", "minä",
                    "sinä", "me", "te", "he", "en", "et", "emme", "ette", "eivät", "nyt",
                    "siis", "kanssa", "mukaan", "koska", "vaan", "vielä", "aina", "hyvin",
                    "paljon", "kaikki", "mitä", "kuka", "missä", "moi", "hei", "kiitos",
                    "uusi", "uuden", "tänään",
                ),
            trigrams =
                setOf(
                    " ja", "ja ", " on", "on ", "ett", "ttä", "tä ", "een", "en ", "aan",
                    "an ", "ssä", "sä ", "lla", "llä", "sta", "stä", "ise", "sen", "nen",
                    "iin", "in ", "ist", "sti", "isi", "ksi", "si ", "hei", "kii", "ito",
                ),
        ),
        LatinProfile(
            code = "cs",
            stopwords =
                setOf(
                    "a", "v", "se", "na", "je", "to", "s", "z", "do", "o", "k", "i", "že",
                    "ale", "jak", "jako", "nebo", "jsou", "byl", "byla", "bylo", "být",
                    "jsme", "jste", "pro", "od", "po", "při", "před", "za", "bez", "není",
                    "tak", "také", "už", "ještě", "jen", "velmi", "tento", "tato", "toto",
                    "který", "která", "které", "vše", "všichni", "když", "kde", "co",
                    "kdo", "ahoj", "děkuji", "nový", "nová", "nové", "dnes",
                ),
            trigrams =
                setOf(
                    " je", "je ", " na", "na ", " se", "se ", " že", "že ", "pro", " př",
                    "pře", "ení", "ní ", "ová", "ání", "stí", "ých", "ch ", "ého", "ho ",
                    "jsm", "sme", "jso", "sou", "ou ", "by ", "byl", "dne", "nes", "kdy",
                ),
        ),
        LatinProfile(
            code = "ro",
            stopwords =
                setOf(
                    "și", "în", "de", "la", "o", "un", "cu", "pe", "nu", "din", "ca", "că",
                    "care", "este", "sunt", "fost", "fi", "pentru", "dar", "sau", "mai",
                    "foarte", "tot", "toate", "acest", "această", "aceste", "el", "ea",
                    "ei", "ele", "eu", "tu", "noi", "voi", "mi", "ți", "se", "ne", "le",
                    "îl", "îi", "am", "ai", "are", "avem", "aveți", "au", "aici", "acum",
                    "când", "unde", "cum", "ce", "cine", "salut", "mulțumesc", "nou", "nouă",
                ),
            trigrams =
                setOf(
                    " și", "și ", " în", "în ", " de", "de ", "est", "ste", "te ", "ent",
                    "ntr", "tru", "pen", "are", "re ", "ea ", "ul ", "lor", "or ", "iun",
                    "une", "căr", "ări", "ții", "ați", "că ", " că", " cu", "cu ", "din",
                ),
        ),
        LatinProfile(
            code = "ca",
            stopwords =
                setOf(
                    "el", "la", "els", "les", "un", "una", "uns", "unes", "del", "dels",
                    "al", "als", "i", "o", "que", "en", "amb", "per", "de", "a", "no",
                    "es", "és", "són", "va", "van", "ser", "estar", "està", "han", "ha",
                    "com", "més", "molt", "però", "també", "tot", "tots", "tota", "totes",
                    "aquest", "aquesta", "aquests", "aquestes", "quan", "on", "qui", "què",
                    "hola", "gràcies", "nou", "nova", "avui", "aquí", "entre", "sobre",
                ),
            trigrams =
                setOf(
                    " de", "de ", " la", "la ", " el", "el ", "que", "ue ", "amb", "mb ",
                    "per", "er ", "est", "sta", "aci", "ció", "ió ", "ent", "nt ", "ts ",
                    "les", "els", "del", "una", " un", " en", " no", "és ", "són", "aig",
                ),
        ),
        LatinProfile(
            code = "hu",
            stopwords =
                setOf(
                    "a", "az", "és", "hogy", "egy", "nem", "is", "de", "vagy", "van", "volt",
                    "lesz", "mint", "már", "még", "csak", "nagyon", "ez", "ezt", "azt",
                    "itt", "ott", "ki", "mi", "ami", "aki", "akik", "amely", "mert", "ha",
                    "akkor", "szerint", "között", "után", "előtt", "alatt", "felett", "ellen",
                    "én", "te", "ő", "mi", "ti", "ők", "nekem", "neked", "neki", "minden",
                    "sem", "szia", "köszönöm", "új", "ma", "igen", "kell", "lehet",
                ),
            trigrams =
                setOf(
                    " az", "az ", " és", "és ", "hog", "ogy", "gy ", "egy", "nem", "em ",
                    "van", "vol", "olt", "sz ", "szt", "meg", "már", "ség", "ság", "nak",
                    "nek", "ben", "ban", "val", "vel", "tte", "tta", "ett", "att", " kö",
                ),
        ),
    )

private val STOPWORD_WEIGHTS: Map<String, Double> =
    buildMap {
        val docFreq = mutableMapOf<String, Int>()
        for (profile in LATIN_PROFILES) {
            for (word in profile.stopwords) {
                docFreq[word] = (docFreq[word] ?: 0) + 1
            }
        }
        for ((word, df) in docFreq) {
            put(word, 2.5 / sqrt(df.toDouble()))
        }
    }

private val TRIGRAM_WEIGHTS: Map<String, Double> =
    buildMap {
        val docFreq = mutableMapOf<String, Int>()
        for (profile in LATIN_PROFILES) {
            for (trigram in profile.trigrams) {
                docFreq[trigram] = (docFreq[trigram] ?: 0) + 1
            }
        }
        for ((trigram, df) in docFreq) {
            put(trigram, 0.45 / sqrt(df.toDouble()))
        }
    }

private val DIACRITIC_WEIGHTS: Map<Char, Map<String, Double>> =
    mapOf(
        'ß' to mapOf("de" to 2.2),
        'ñ' to mapOf("es" to 2.0),
        '¿' to mapOf("es" to 2.0),
        '¡' to mapOf("es" to 2.0),
        'ã' to mapOf("pt" to 1.8),
        'õ' to mapOf("pt" to 1.8),
        'ğ' to mapOf("tr" to 2.2),
        'ı' to mapOf("tr" to 2.2),
        'ş' to mapOf("tr" to 2.2),
        'ł' to mapOf("pl" to 2.2),
        'ą' to mapOf("pl" to 2.0),
        'ć' to mapOf("pl" to 1.8),
        'ę' to mapOf("pl" to 2.0),
        'ń' to mapOf("pl" to 2.0),
        'ś' to mapOf("pl" to 2.0),
        'ź' to mapOf("pl" to 2.0),
        'ż' to mapOf("pl" to 2.2),
        'ř' to mapOf("cs" to 2.2),
        'ě' to mapOf("cs" to 2.2),
        'ů' to mapOf("cs" to 2.2),
        'ď' to mapOf("cs" to 1.8),
        'ť' to mapOf("cs" to 1.8),
        'ň' to mapOf("cs" to 1.8),
        'č' to mapOf("cs" to 1.5),
        'š' to mapOf("cs" to 1.5),
        'ž' to mapOf("cs" to 1.5),
        'ő' to mapOf("hu" to 2.2),
        'ű' to mapOf("hu" to 2.2),
        'ș' to mapOf("ro" to 2.2),
        'ț' to mapOf("ro" to 2.2),
        'ă' to mapOf("ro" to 1.3, "vi" to 1.3),
        'đ' to mapOf("vi" to 2.2),
        'ơ' to mapOf("vi" to 2.2),
        'ư' to mapOf("vi" to 2.2),
        'å' to mapOf("sv" to 1.0, "no" to 1.0, "da" to 1.0),
        'æ' to mapOf("no" to 1.4, "da" to 1.4),
        'ø' to mapOf("no" to 1.4, "da" to 1.4),
        'ä' to mapOf("de" to 0.9, "fi" to 0.9, "sv" to 0.9),
        'ö' to mapOf("de" to 0.8, "fi" to 0.8, "sv" to 0.8, "tr" to 0.8, "hu" to 0.8),
        'ü' to mapOf("de" to 0.9, "tr" to 0.9, "hu" to 0.9),
        'ç' to mapOf("fr" to 0.9, "pt" to 0.9, "ca" to 0.9, "tr" to 0.9),
        'à' to mapOf("fr" to 0.7, "it" to 0.7, "ca" to 0.7, "vi" to 0.4),
        'è' to mapOf("fr" to 0.8, "it" to 0.8, "ca" to 0.8, "vi" to 0.4),
        'é' to mapOf("fr" to 0.5, "es" to 0.5, "pt" to 0.5, "hu" to 0.5, "cs" to 0.5, "ca" to 0.5, "vi" to 0.4),
        'ê' to mapOf("fr" to 0.9, "pt" to 0.9, "vi" to 0.6),
        'î' to mapOf("fr" to 0.9, "ro" to 1.2),
        'ô' to mapOf("fr" to 0.9, "pt" to 0.9, "vi" to 0.6),
        'û' to mapOf("fr" to 1.0),
        'ó' to mapOf("es" to 0.6, "pl" to 0.6, "hu" to 0.6, "pt" to 0.4, "cs" to 0.4),
        'í' to mapOf("es" to 0.6, "pt" to 0.5, "hu" to 0.6, "cs" to 0.6, "ca" to 0.5),
        'ú' to mapOf("es" to 0.6, "pt" to 0.5, "hu" to 0.6, "cs" to 0.6, "ca" to 0.5),
        'á' to mapOf("es" to 0.6, "pt" to 0.5, "hu" to 0.6, "cs" to 0.6, "vi" to 0.4),
        'ỳ' to mapOf("vi" to 2.0),
        'ỷ' to mapOf("vi" to 2.0),
        'ỹ' to mapOf("vi" to 2.0),
        'ỵ' to mapOf("vi" to 2.0),
        'ả' to mapOf("vi" to 2.0),
        'ạ' to mapOf("vi" to 2.0),
        'ấ' to mapOf("vi" to 2.2),
        'ầ' to mapOf("vi" to 2.2),
        'ẩ' to mapOf("vi" to 2.2),
        'ẫ' to mapOf("vi" to 2.2),
        'ậ' to mapOf("vi" to 2.2),
        'ắ' to mapOf("vi" to 2.2),
        'ằ' to mapOf("vi" to 2.2),
        'ẳ' to mapOf("vi" to 2.2),
        'ẵ' to mapOf("vi" to 2.2),
        'ặ' to mapOf("vi" to 2.2),
        'ế' to mapOf("vi" to 2.2),
        'ề' to mapOf("vi" to 2.2),
        'ể' to mapOf("vi" to 2.2),
        'ễ' to mapOf("vi" to 2.2),
        'ệ' to mapOf("vi" to 2.2),
        'ố' to mapOf("vi" to 2.2),
        'ồ' to mapOf("vi" to 2.2),
        'ổ' to mapOf("vi" to 2.2),
        'ỗ' to mapOf("vi" to 2.2),
        'ộ' to mapOf("vi" to 2.2),
        'ớ' to mapOf("vi" to 2.2),
        'ờ' to mapOf("vi" to 2.2),
        'ở' to mapOf("vi" to 2.2),
        'ỡ' to mapOf("vi" to 2.2),
        'ợ' to mapOf("vi" to 2.2),
        'ứ' to mapOf("vi" to 2.2),
        'ừ' to mapOf("vi" to 2.2),
        'ử' to mapOf("vi" to 2.2),
        'ữ' to mapOf("vi" to 2.2),
        'ự' to mapOf("vi" to 2.2),
    )

private fun detectLatinLanguage(cleanedText: String): String? {
    val letterCount = cleanedText.count(Char::isLetter)
    if (letterCount < MIN_LATIN_LETTERS) {
        return null
    }
    val lower = cleanedText.lowercase()
    val scores = DoubleArray(LATIN_PROFILES.size)
    val indexByCode = LATIN_PROFILES.withIndex().associate { (index, profile) -> profile.code to index }

    val wordCounts = mutableMapOf<String, Int>()
    for (token in lower.split(' ')) {
        if (token.isNotEmpty()) {
            wordCounts[token] = (wordCounts[token] ?: 0) + 1
        }
    }
    for ((word, rawCount) in wordCounts) {
        val weight = STOPWORD_WEIGHTS[word] ?: continue
        val effectiveCount = rawCount.coerceAtMost(2)
        for (i in LATIN_PROFILES.indices) {
            if (word in LATIN_PROFILES[i].stopwords) {
                scores[i] += weight * effectiveCount
            }
        }
    }

    for (ch in lower) {
        val boosts = DIACRITIC_WEIGHTS[ch] ?: continue
        for ((code, boost) in boosts) {
            val idx = indexByCode[code] ?: continue
            scores[idx] += boost
        }
    }

    val padded = " $lower "
    val seenTrigrams = mutableMapOf<String, Int>()
    for (i in 0..padded.length - 3) {
        val trigram = padded.substring(i, i + 3)
        if (trigram in TRIGRAM_WEIGHTS) {
            seenTrigrams[trigram] = (seenTrigrams[trigram] ?: 0) + 1
        }
    }
    for ((trigram, rawCount) in seenTrigrams) {
        val weight = TRIGRAM_WEIGHTS[trigram] ?: continue
        val effectiveCount = rawCount.coerceAtMost(2)
        for (i in LATIN_PROFILES.indices) {
            if (trigram in LATIN_PROFILES[i].trigrams) {
                scores[i] += weight * effectiveCount
            }
        }
    }

    var bestIndex = -1
    var bestScore = 0.0
    var secondScore = 0.0
    for (i in scores.indices) {
        val score = scores[i]
        if (score > bestScore) {
            secondScore = bestScore
            bestScore = score
            bestIndex = i
        } else if (score > secondScore) {
            secondScore = score
        }
    }

    if (bestIndex < 0 || bestScore < MIN_LATIN_SCORE || bestScore - secondScore < MIN_LATIN_MARGIN) {
        return null
    }
    return LATIN_PROFILES[bestIndex].code
}
