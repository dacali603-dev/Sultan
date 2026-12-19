package com.emad.medapp

import android.app.Activity
import android.app.AlertDialog
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.*

// ==================== 1. قاعدة البيانات المحلية (SQLite) ====================
class MedDbHelper(context: Context) : SQLiteOpenHelper(context, "med_catalog.db", null, 6) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE categories (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT UNIQUE NOT NULL
            )
        """)
        db.execSQL("""
            CREATE TABLE scientific_names (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                category_id INTEGER NOT NULL,
                name TEXT UNIQUE NOT NULL,
                generation TEXT DEFAULT 'عام / غير محدد',
                classification TEXT DEFAULT '',
                brands_summary TEXT DEFAULT '',
                indications TEXT DEFAULT '',
                mechanism TEXT DEFAULT '',
                contraindications TEXT DEFAULT '',
                interactions TEXT DEFAULT '',
                image_path TEXT,
                FOREIGN KEY(category_id) REFERENCES categories(id) ON DELETE CASCADE
            )
        """)
        db.execSQL("""
            CREATE TABLE brands (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                sci_id INTEGER NOT NULL,
                name TEXT NOT NULL,
                strength TEXT,
                form TEXT,
                notes TEXT,
                image_path TEXT,
                FOREIGN KEY(sci_id) REFERENCES scientific_names(id) ON DELETE CASCADE
            )
        """)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE scientific_names ADD COLUMN indications TEXT DEFAULT ''")
            db.execSQL("ALTER TABLE scientific_names ADD COLUMN mechanism TEXT DEFAULT ''")
            db.execSQL("ALTER TABLE scientific_names ADD COLUMN contraindications TEXT DEFAULT ''")
        }
        if (oldVersion < 3) {
            db.execSQL("ALTER TABLE scientific_names ADD COLUMN classification TEXT DEFAULT ''")
        }
        if (oldVersion < 4) {
            db.execSQL("ALTER TABLE scientific_names ADD COLUMN brands_summary TEXT DEFAULT ''")
            db.execSQL("ALTER TABLE scientific_names ADD COLUMN image_path TEXT")
        }
        if (oldVersion < 5) {
            db.execSQL("ALTER TABLE scientific_names ADD COLUMN generation TEXT DEFAULT 'عام / غير محدد'")
        }
        if (oldVersion < 6) {
            db.execSQL("ALTER TABLE scientific_names ADD COLUMN interactions TEXT DEFAULT ''")
        }
    }

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
    }
}

private data class SciInfoRow(
    val generation: String,
    val classification: String,
    val brandsSummary: String,
    val indications: String,
    val mechanism: String,
    val contraindications: String,
    val interactions: String,
    val imagePath: String?
)

private data class DrugTreeProfile(
    val categoryName: String,
    val generationName: String,
    val classificationText: String,
    val mechanismHint: String,
    val contraindicationsHint: String,
    val interactionsHint: String
)

// ==================== 2. الواجهة والمنطق الكامل ====================
class MainActivity : Activity() {

    private lateinit var db: MedDbHelper
    private lateinit var rootLayout: LinearLayout
    private lateinit var brandHeader: TextView
    private lateinit var topBar: LinearLayout
    private lateinit var headerTitle: TextView
    private lateinit var backBtn: Button
    private lateinit var catalogBtn: Button
    private lateinit var themeBtn: Button
    private lateinit var editToggleBtn: ToggleButton

    private lateinit var searchBar: EditText
    private lateinit var scrollView: ScrollView
    private lateinit var mainContainer: LinearLayout

    // حقول الصفحة الأولى (إضافة وجلب الصنف مباشرة)
    private lateinit var entryPanel: LinearLayout
    private lateinit var sciNameInput: EditText
    private lateinit var fetchBtn: Button
    private lateinit var classInput: EditText
    private lateinit var brandsInput: EditText
    private lateinit var indInput: EditText
    private lateinit var mechInput: EditText
    private lateinit var contraInput: EditText
    private lateinit var interInput: EditText
    private lateinit var sciPreview: ImageView
    private lateinit var saveEntryBtn: Button
    private lateinit var backupBtn: Button

    // 0 = صفحة الإدخال والجلب الأولى، 1 = العائلات، 2 = الأجيال، 3 = الأصناف، 4 = تفاصيل الصنف والبدائل
    private var currentLevel = 0
    private var selectedCatId = -1L
    private var selectedCatName = ""
    private var selectedGenName = ""
    private var selectedSciId = -1L
    private var selectedSciName = ""
    private var selectedSciGen = ""
    private var selectedSciClass = ""
    private var selectedSciBrandsSum = ""
    private var selectedSciInd = ""
    private var selectedSciMech = ""
    private var selectedSciContra = ""
    private var selectedSciInter = ""
    private var selectedSciImg: String? = null

    private var currentEntryImgPath: String? = null
    private var imageTargetIsScientific = true
    private var tempBrandImgPath: String? = null
    private var tempBrandImgView: ImageView? = null

    private var editMode = false
    private var isDarkMode = true

    private val REQ_PICK_IMAGE = 101
    private val REQ_CAMERA = 102
    private val REQ_IMPORT_JSON = 103

    private var bgColor = Color.parseColor("#121212")
    private var cardColor = Color.parseColor("#1E1E1E")
    private var imgBgColor = Color.parseColor("#2B2B2B")
    private var textPrimary = Color.parseColor("#EAEAEA")
    private var textSecondary = Color.parseColor("#A0A0A0")
    private val accentColor = Color.parseColor("#2A9D8F")
    private val dangerColor = Color.parseColor("#E76F51")

    private val arabicToGenericMap = mapOf(
        "اموكساسلين" to "Amoxicillin",
        "أموكساسلين" to "Amoxicillin",
        "اموكسيسيلين" to "Amoxicillin",
        "أموكسيسيلين" to "Amoxicillin",
        "اوجمنتين" to "Amoxicillin",
        "باراسيتامول" to "Acetaminophen",
        "اسيتامينوفين" to "Acetaminophen",
        "ايبوبروفين" to "Ibuprofen",
        "إيبوبروفين" to "Ibuprofen",
        "ازيثرومايسين" to "Azithromycin",
        "أزيثرومايسين" to "Azithromycin",
        "سيبروفلوكساسين" to "Ciprofloxacin",
        "مترونيدازول" to "Metronidazole",
        "اوميبرازول" to "Omeprazole",
        "أوميبرازول" to "Omeprazole",
        "ديكلوفيناك" to "Diclofenac",
        "سيفكسيم" to "Cefixime",
        "سيفالكسين" to "Cephalexin",
        "سيفترياكسون" to "Ceftriaxone",
        "ميتفورمين" to "Metformin",
        "أتورفاستاتين" to "Atorvastatin",
        "اتورفاستاتين" to "Atorvastatin",
        "لوسارتان" to "Losartan",
        "أملوديبين" to "Amlodipine",
        "املوديبين" to "Amlodipine",
        "أسبرين" to "Aspirin",
        "اسبرين" to "Aspirin",
        "كلوبيدوغريل" to "Clopidogrel",
        "ليفوثيروكسين" to "Levothyroxine",
        "سيتيريزين" to "Cetirizine",
        "لوراتادين" to "Loratadine",
        "بانتوبرازول" to "Pantoprazole"
    )

    private val treeProfiles = mapOf(
        "amoxicillin" to DrugTreeProfile(
            categoryName = "مضادات البكتيريا — بيتا لاكتام",
            generationName = "البنسلينات الأمينية (الجيل المطوّر)",
            classificationText = "مضادات البكتيريا ← بيتا لاكتام ← بنسلينات أمينية",
            mechanismHint = "يرتبط ببروتينات رابطة للبنسلين (PBPs) فيمنع بناء جدار الخلية البكتيرية (قاتل للبكتيريا)؛ ومع الكلافولانات يُثبّط إنزيمات بيتا-لاكتاماز.",
            contraindicationsHint = "فرط تحسس شديد سابق للبنسلينات أو بيتا-لاكتام، أو يرقان ركودي/خلل كبدي سابق مرتبط بالكلافولانات.",
            interactionsHint = "ميثوتريكسات (يرفع السمية)، وارفارين/مميعات (تغيّر INR)، ألوبيورينول (يزيد الطفح)، بروبينيسيد."
        ),
        "metformin" to DrugTreeProfile(
            categoryName = "أدوية السكري والأيض",
            generationName = "البيجوانيدات (الخط الأول)",
            classificationText = "أدوية السكري ← بيجوانيدات ← ميتفورمين",
            mechanismHint = "يقلل إنتاج الجلوكوز في الكبد ويحسّن حساسية الأنسجة للأنسولين دون تحفيز إفراز الأنسولين المباشر.",
            contraindicationsHint = "قصور كلوي شديد، حماض استقلابي أو حماض كيتوني سكري، قصور كبدي أو قلبي حاد.",
            interactionsHint = "المواد الظليلة اليودية (تأجيل مؤقت حسب الكلى)، الكحول، بعض مدرات البول أو مثبطات الكربونيك أنهيدراز."
        ),
        "cephalexin" to DrugTreeProfile(
            categoryName = "مضادات البكتيريا — بيتا لاكتام",
            generationName = "السيفالوسبورينات — الجيل الأول",
            classificationText = "مضادات البكتيريا ← بيتا لاكتام ← سيفالوسبورينات (الجيل 1)",
            mechanismHint = "يثبّط تصنيع جدار الخلية البكتيرية بالارتباط بـ PBPs، بفعالية قوية ضد موجبات الجرام.",
            contraindicationsHint = "حساسية مفرطة سابقة للسيفالوسبورينات أو تفاعل تأقي شديد للبنسلينات.",
            interactionsHint = "بروبينيسيد، ميتفورمين (قد يرفع تركيزه)، مضادات التخثر."
        ),
        "cefuroxime" to DrugTreeProfile(
            categoryName = "مضادات البكتيريا — بيتا لاكتام",
            generationName = "السيفالوسبورينات — الجيل الثاني",
            classificationText = "مضادات البكتيريا ← بيتا لاكتام ← سيفالوسبورينات (الجيل 2)",
            mechanismHint = "يمنع بناء جدار الخلية البكتيرية مع ثبات أفضل تجاه بعض بيتا-لاكتاماز مقارنة بالجيل الأول.",
            contraindicationsHint = "فرط تحسس شديد للسيفالوسبورينات.",
            interactionsHint = "مضادات الحموضة/PPIs، وارفارين، مدرات البول القوية."
        ),
        "cefixime" to DrugTreeProfile(
            categoryName = "مضادات البكتيريا — بيتا لاكتام",
            generationName = "السيفالوسبورينات — الجيل الثالث",
            classificationText = "مضادات البكتيريا ← بيتا لاكتام ← سيفالوسبورينات (الجيل 3)",
            mechanismHint = "يثبّط جدار الخلية البكتيرية بفعالية عالية ضد سالبات الجرام.",
            contraindicationsHint = "فرط تحسس شديد للسيفالوسبورينات.",
            interactionsHint = "وارفارين، كاربامازيبين."
        ),
        "ceftriaxone" to DrugTreeProfile(
            categoryName = "مضادات البكتيريا — بيتا لاكتام",
            generationName = "السيفالوسبورينات — الجيل الثالث",
            classificationText = "مضادات البكتيريا ← بيتا لاكتام ← سيفالوسبورينات (الجيل 3)",
            mechanismHint = "يثبّط بناء جدار الخلية البكتيرية مع عمر نصفي طويل.",
            contraindicationsHint = "فرط تحسس شديد للسيفالوسبورينات؛ يُمنع خلطه بمحاليل كالسيوم وريدية لدى حديثي الولادة.",
            interactionsHint = "محاليل الكالسيوم الوريدية، وارفارين، أمينوغليكوزيدات."
        ),
        "azithromycin" to DrugTreeProfile(
            categoryName = "مضادات البكتيريا — ماكروليدات",
            generationName = "الجيل الثاني / أزاليدات",
            classificationText = "مضادات البكتيريا ← ماكروليدات ← أزاليدات",
            mechanismHint = "يرتبط بالوحدة الريبوسومية 50S فيثبّط تصنيع البروتين البكتيري.",
            contraindicationsHint = "يرقان ركودي/خلل كبدي سابق مع أزيثروميسين، أو إطالة QT شديدة.",
            interactionsHint = "أدوية مطيلة لـ QT، ديجوكسين، وارفارين، مضادات الحموضة."
        ),
        "ciprofloxacin" to DrugTreeProfile(
            categoryName = "مضادات البكتيريا — فلوروكينولونات",
            generationName = "الجيل الثاني",
            classificationText = "مضادات البكتيريا ← فلوروكينولونات (الجيل 2)",
            mechanismHint = "يثبّط إنزيمي DNA gyrase و topoisomerase IV فيمنع تضاعف DNA البكتيري.",
            contraindicationsHint = "حساسية للكينولونات؛ خطر اعتلال الأوتار والاعتلال العصبي.",
            interactionsHint = "الكالسيوم/الحديد/الألومنيوم/المغنيسيوم، ثيوفيلين، تيزانيدين، وارفارين."
        ),
        "metronidazole" to DrugTreeProfile(
            categoryName = "مضادات البكتيريا — لاهوائيات وطفيليات",
            generationName = "نيتروإيميدازول",
            classificationText = "مضادات البكتيريا ← لاهوائيات ← نيتروإيميدازول",
            mechanismHint = "يُختزل داخل الكائنات اللاهوائية فيُحدث تلفاً في الحمض النووي DNA.",
            contraindicationsHint = "فرط التحسس له، والثلث الأول من الحمل في بعض الدواعي.",
            interactionsHint = "وارفارين، ليثيوم، فينيتوين، سيكلوسبورين."
        ),
        "acetaminophen" to DrugTreeProfile(
            categoryName = "الجهاز العصبي والألم — مسكنات وخافضات حرارة",
            generationName = "مشتقات بارا-أمينوفينول",
            classificationText = "مسكنات وخافضات حرارة ← بارا-أمينوفينول",
            mechanismHint = "يُثبّط تصنيع البروستاجلاندين مركزياً في الجهاز العصبي المركزي لخفض الحرارة وتسكين الألم.",
            contraindicationsHint = "قصور كبدي حاد أو حساسية للمادة الفعّالة.",
            interactionsHint = "وارفارين (مع الاستخدام المتكرر بجرعات عالية)، أدوية محفزة للإنزيمات الكبدية."
        ),
        "ibuprofen" to DrugTreeProfile(
            categoryName = "الجهاز العصبي والألم — مضادات التهاب غير ستيرويدية",
            generationName = "مشتقات حمض البروبيونيك (NSAIDs)",
            classificationText = "مضادات التهاب غير ستيرويدية ← حمض البروبيونيك",
            mechanismHint = "يثبّط إنزيمي COX-1 و COX-2 فيقلل إنتاج البروستاجلاندين المسببة للألم والالتهاب.",
            contraindicationsHint = "قرحة/نزف هضمي نشط، قصور كلوي أو قلبي شديد، ربو مرتبط بـ NSAIDs.",
            interactionsHint = "مميعات الدم، أسبرين، مثبطات ACE ومدرات البول، ليثيوم، ميثوتريكسات."
        ),
        "omeprazole" to DrugTreeProfile(
            categoryName = "الجهاز الهضمي — الحموضة والقرحة",
            generationName = "مثبطات مضخة البروتون (PPIs)",
            classificationText = "الجهاز الهضمي ← مثبطات مضخة البروتون",
            mechanismHint = "يرتبط بشكل غير عكسي بمضخة H+/K+-ATPase في الخلايا الجدارية للمعدة فيمنع إفراز الحمض.",
            contraindicationsHint = "فرط تحسس لمثبطات مضخة البروتون.",
            interactionsHint = "كلوبيدوغريل، ميثوتريكسات، أدوية تعتمد على حموضة المعدة."
        )
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        db = MedDbHelper(this)

        val prefs = getSharedPreferences("med_prefs", Context.MODE_PRIVATE)
        isDarkMode = prefs.getBoolean("dark_mode", true)

        rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 20, 20, 18)
        }

        // 1. اسم التطبيق ثابت بالأعلى
        brandHeader = TextView(this).apply {
            text = "Emad faisal drugs"
            textSize = 19f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(12, 10, 12, 10)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 8 }
        }
        rootLayout.addView(brandHeader)

        // 2. شريط التنقل ثابت
        topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, 8)
        }
        backBtn = Button(this).apply {
            text = "◀"
            textSize = 13f
            minWidth = 0
            minimumWidth = 0
            setPadding(14, 8, 14, 8)
            visibility = View.GONE
            setOnClickListener { goBack() }
        }
        headerTitle = TextView(this).apply {
            text = "إضافة وجلب صنف"
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = 6; marginEnd = 6
            }
        }
        catalogBtn = Button(this).apply {
            text = "🌳 الشجرة"
            textSize = 12f
            minWidth = 0
            minimumWidth = 0
            setPadding(12, 8, 12, 8)
            setOnClickListener {
                searchBar.setText("")
                currentLevel = 1
                refreshView()
            }
        }
        themeBtn = Button(this).apply {
            text = "☀️"
            textSize = 12f
            minWidth = 0
            minimumWidth = 0
            setPadding(12, 8, 12, 8)
            setOnClickListener {
                isDarkMode = !isDarkMode
                prefs.edit().putBoolean("dark_mode", isDarkMode).apply()
                applyTheme()
            }
        }
        editToggleBtn = ToggleButton(this).apply {
            textOff = "🔒"; textOn = "🔓"; text = "🔒"
            textSize = 12f
            minWidth = 0
            minimumWidth = 0
            setPadding(10, 8, 10, 8)
            setOnCheckedChangeListener { _, isChecked ->
                editMode = isChecked
                refreshView()
            }
        }
        topBar.addView(backBtn)
        topBar.addView(headerTitle)
        topBar.addView(catalogBtn)
        topBar.addView(themeBtn)
        topBar.addView(editToggleBtn)
        rootLayout.addView(topBar)

        // 3. شريط البحث ثابت أعلى المحتوى دائماً
        searchBar = EditText(this).apply {
            hint = "🔍 ابحث بالاسم العلمي، التجاري، الشجرة، أو الجيل..."
            maxLines = 1
            setPadding(22, 14, 22, 14)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 10 }
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) {
                    val q = s?.toString()?.trim() ?: ""
                    if (q.isNotEmpty()) showSearchResults(q)
                    else refreshView()
                }
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            })
        }
        rootLayout.addView(searchBar)

        // 4. منطقة التمرير للمحتوى فقط
        scrollView = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        val contentHolder = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        entryPanel = buildEntryPanel()
        mainContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        contentHolder.addView(entryPanel)
        contentHolder.addView(mainContainer)
        scrollView.addView(contentHolder)
        rootLayout.addView(scrollView)

        setContentView(rootLayout)
        applyTheme()
    }

    private fun buildEntryPanel(): LinearLayout {
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(16, 16, 16, 16) }
        sciNameInput = EditText(this).apply { hint = "الاسم العلمي (عربي أو إنجليزي - مثال: ميتفورمين)"; setPadding(14, 14, 14, 14) }
        fetchBtn = Button(this).apply {
            text = "🌐 جلب تلقائي + فرز الشجرة والجيل (openFDA)"
            setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = 8; bottomMargin = 10 }
            setOnClickListener {
                val name = sciNameInput.text.toString().trim()
                if (name.isEmpty()) { toast("اكتب الاسم العلمي أولاً"); return@setOnClickListener }
                fetchAndClassify(name)
            }
        }
        classInput = EditText(this).apply { hint = "شجرة التصنيف (العائلة ← الفرع ← الجيل)"; setPadding(14, 12, 14, 12) }
        brandsInput = EditText(this).apply { hint = "الأسماء التجارية (مثال: جلوكوفاج، أوجمنتين)"; setPadding(14, 12, 14, 12) }
        indInput = EditText(this).apply { hint = "دواعي الاستخدام"; setPadding(14, 12, 14, 12) }
        mechInput = EditText(this).apply { hint = "آلية العمل (كيف يشتغل الدواء)"; setPadding(14, 12, 14, 12) }
        contraInput = EditText(this).apply { hint = "موانع الاستخدام"; setPadding(14, 12, 14, 12) }
        interInput = EditText(this).apply { hint = "التداخلات الدوائية"; setPadding(14, 12, 14, 12) }

        sciPreview = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(260, 190).apply { gravity = Gravity.CENTER; topMargin = 12; bottomMargin = 8 }
            scaleType = ImageView.ScaleType.FIT_CENTER
            setOnClickListener {
                val p = currentEntryImgPath
                if (p != null && File(p).exists()) {
                    showImageEditorDialog(sciNameInput.text.toString().ifBlank { "صورة الصنف" }, p) {
                        sciPreview.setImageBitmap(BitmapFactory.decodeFile(p))
                    }
                }
            }
        }

        val imgRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        imgRow.addView(Button(this).apply {
            text = "📷 تصوير"
            setOnClickListener { imageTargetIsScientific = true; startActivityForResult(Intent(MediaStore.ACTION_IMAGE_CAPTURE), REQ_CAMERA) }
        })
        imgRow.addView(Button(this).apply {
            text = "🖼️ صورة"
            setOnClickListener { imageTargetIsScientific = true; startActivityForResult(Intent(Intent.ACTION_PICK, MediaStore.Images.Media.EXTERNAL_CONTENT_URI), REQ_PICK_IMAGE) }
        })
        imgRow.addView(Button(this).apply {
            text = "✖"
            setOnClickListener { currentEntryImgPath = null; sciPreview.setImageDrawable(null) }
        })

        val bottomRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = 14 }
        }
        saveEntryBtn = Button(this).apply {
            text = "💾 حفظ وفتح الشجرة"; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.3f).apply { marginEnd = 10 }
            setOnClickListener { saveEntryAndOpenSortedView() }
        }
        backupBtn = Button(this).apply {
            text = "📦 JSON"
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.7f)
            setOnClickListener { showDataMenuDialog() }
        }
        bottomRow.addView(saveEntryBtn); bottomRow.addView(backupBtn)

        panel.addView(sciNameInput); panel.addView(fetchBtn); panel.addView(classInput); panel.addView(brandsInput)
        panel.addView(indInput); panel.addView(mechInput); panel.addView(contraInput); panel.addView(interInput)
        panel.addView(sciPreview); panel.addView(imgRow); panel.addView(bottomRow)
        return panel
    }

    private fun applyThemePalette() {
        if (isDarkMode) {
            bgColor = Color.parseColor("#121212"); cardColor = Color.parseColor("#1E1E1E"); imgBgColor = Color.parseColor("#2B2B2B")
            textPrimary = Color.parseColor("#EAEAEA"); textSecondary = Color.parseColor("#A0A0A0")
        } else {
            bgColor = Color.parseColor("#F4F6F8"); cardColor = Color.parseColor("#FFFFFF"); imgBgColor = Color.parseColor("#E5E9EE")
            textPrimary = Color.parseColor("#182026"); textSecondary = Color.parseColor("#5C6B73")
        }
    }

    private fun applyTheme() {
        applyThemePalette()
        window.decorView.setBackgroundColor(bgColor); rootLayout.setBackgroundColor(bgColor)
        themeBtn.text = if (isDarkMode) "☀️" else "🌙"
        brandHeader.setTextColor(accentColor); brandHeader.background = roundBg(cardColor, 16f)
        for (b in listOf(backBtn, catalogBtn, themeBtn, editToggleBtn, backupBtn)) { b.setTextColor(textPrimary); b.background = roundBg(cardColor, 16f) }
        headerTitle.setTextColor(textPrimary)
        searchBar.setTextColor(textPrimary); searchBar.setHintTextColor(textSecondary); searchBar.background = roundBg(cardColor, 18f)
        entryPanel.background = roundBg(cardColor, 20f)
        for (et in listOf(sciNameInput, classInput, brandsInput, indInput, mechInput, contraInput, interInput)) { et.setTextColor(textPrimary); et.setHintTextColor(textSecondary) }
        sciPreview.setBackgroundColor(imgBgColor)
        fetchBtn.background = roundBg(Color.parseColor("#455A64"), 16f)
        saveEntryBtn.background = roundBg(accentColor, 16f)
        refreshView()
    }

    private fun refreshView() {
        mainContainer.removeAllViews()
        val searching = searchBar.text?.toString()?.trim()?.isNotEmpty() == true
        if (searching) { entryPanel.visibility = View.GONE; backBtn.visibility = View.VISIBLE; headerTitle.text = "نتائج البحث"; return }

        when (currentLevel) {
            0 -> { entryPanel.visibility = View.VISIBLE; backBtn.visibility = View.GONE; headerTitle.text = "إضافة وجلب" }
            1 -> { entryPanel.visibility = View.GONE; backBtn.visibility = View.VISIBLE; headerTitle.text = "العائلات"; loadCategories() }
            2 -> { entryPanel.visibility = View.GONE; backBtn.visibility = View.VISIBLE; headerTitle.text = "الأجيال"; loadGenerations(selectedCatId) }
            3 -> { entryPanel.visibility = View.GONE; backBtn.visibility = View.VISIBLE; headerTitle.text = "الأصناف"; loadScientificByGeneration(selectedCatId, selectedGenName) }
            4 -> { entryPanel.visibility = View.GONE; backBtn.visibility = View.VISIBLE; headerTitle.text = selectedSciName; addScientificInfoBanner(); loadBrands(selectedSciId) }
        }
    }

    private fun goBack() {
        if (searchBar.text?.toString()?.trim()?.isNotEmpty() == true) { searchBar.setText(""); return }
        if (currentLevel > 0) { currentLevel--; refreshView() }
    }

    override fun onBackPressed() {
        if (currentLevel > 0 || searchBar.text?.toString()?.trim()?.isNotEmpty() == true) goBack() else super.onBackPressed()
    }

    // ==================== دعم جميع الأسماء العربية + openFDA ====================
    private fun containsArabic(s: String): Boolean = s.any { it in '\u0600'..'\u06FF' }

    private fun resolveGenericQuery(rawName: String, onResolved: (String) -> Unit) {
        val cleaned = rawName.trim()
        arabicToGenericMap[cleaned]?.let { onResolved(it); return }
        val normalized = cleaned.replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا')
        arabicToGenericMap[normalized]?.let { onResolved(it); return }

        if (!containsArabic(cleaned)) { onResolved(cleaned); return }

        Thread {
            val translated = translateArToEn(cleaned)
            val candidate = translated?.replace(Regex("[^A-Za-z\\s-]"), "")?.trim()?.takeIf { it.isNotBlank() } ?: cleaned
            runOnUiThread { onResolved(candidate) }
        }.start()
    }

    private fun matchTreeProfile(queryName: String, item: JSONObject?): DrugTreeProfile {
        val lower = queryName.lowercase(Locale.US)
        treeProfiles.entries.firstOrNull { (k, _) -> lower.contains(k) }?.let { return it.value }

        val epc = item?.optJSONObject("openfda")?.optJSONArray("pharm_class_epc")
            ?.optString(0, "")?.replace(Regex("\\s*\\[[^]]*\\]"), "")?.trim() ?: ""
        val gen = if (epc.isNotBlank()) cleanTranslatedText(translateEnToAr(epc) ?: epc) else "عام / غير محدد"
        val cat = when {
            lower.contains("cillin") || lower.contains("cef") || lower.contains("mycin") || lower.contains("floxacin") -> "مضادات البكتيريا"
            lower.contains("formin") || lower.contains("gliptin") || lower.contains("gliflozin") -> "أدوية السكري والأيض"
            lower.contains("statin") || lower.contains("sartan") || lower.contains("pril") || lower.contains("dipine") -> "القلب والأوعية"
            epc.contains("antibacterial", true) -> "مضادات البكتيريا"
            else -> "أصناف متنوعة"
        }
        return DrugTreeProfile(cat, gen, if (epc.isNotBlank()) "$cat ← $gen" else cat, "", "", "")
    }

    private fun fetchAndClassify(sciName: String) {
        fetchBtn.isEnabled = false
        val oldText = fetchBtn.text
        fetchBtn.text = "⏳ جارٍ الترجمة والجلب..."

        resolveGenericQuery(sciName) { queryName ->
            Thread {
                var profile = DrugTreeProfile("أصناف متنوعة", "عام / غير محدد", "", "", "", "")
                var ind = ""; var mech = ""; var contra = ""; var inter = ""
                var err: String? = null

                try {
                    val encoded = URLEncoder.encode("\"$queryName\"", "UTF-8")
                    val urlStr = "https://api.fda.gov/drug/label.json?search=(openfda.generic_name:$encoded+OR+openfda.substance_name:$encoded)&limit=1"
                    val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                        requestMethod = "GET"; connectTimeout = 20000; readTimeout = 20000
                    }
                    if (conn.responseCode == 200) {
                        val body = conn.inputStream.bufferedReader().use { it.readText() }
                        val results = JSONObject(body).optJSONArray("results")
                        if (results != null && results.length() > 0) {
                            val item = results.getJSONObject(0)
                            profile = matchTreeProfile(queryName, item)
                            val rawInd = extractFdaField(item, "indications_and_usage")
                            val rawMech = extractFdaField(item, "mechanism_of_action")
                            val rawContra = extractFdaField(item, "contraindications")
                            val rawInter = extractFdaField(item, "drug_interactions")
                            if (rawInd.isNotBlank()) ind = cleanTranslatedText(translateEnToAr(rawInd) ?: rawInd)
                            mech = if (rawMech.isNotBlank()) cleanTranslatedText(translateEnToAr(rawMech) ?: rawMech) else profile.mechanismHint
                            contra = if (rawContra.isNotBlank()) cleanTranslatedText(translateEnToAr(rawContra) ?: rawContra) else profile.contraindicationsHint
                            inter = if (rawInter.isNotBlank()) cleanTranslatedText(translateEnToAr(rawInter) ?: rawInter) else profile.interactionsHint
                        } else {
                            profile = matchTreeProfile(queryName, null)
                            if (profile.mechanismHint.isBlank()) err = "لم يُعثر على سجل لـ $queryName"
                        }
                    } else {
                        profile = matchTreeProfile(queryName, null)
                        if (profile.mechanismHint.isBlank()) err = "تعذر الوصول (رمز ${conn.responseCode})"
                    }
                    conn.disconnect()
                } catch (e: Exception) {
                    profile = matchTreeProfile(queryName, null)
                    if (profile.mechanismHint.isBlank()) err = "خطأ: ${e.message ?: "تحقق من الإنترنت"}"
                }

                runOnUiThread {
                    fetchBtn.isEnabled = true; fetchBtn.text = oldText
                    if (err != null) { toast(err) }
                    else {
                        classInput.setText(profile.classificationText)
                        if (ind.isNotBlank()) indInput.setText(ind)
                        if (profile.mechanismHint.isNotBlank() || mech.isNotBlank()) mechInput.setText(mech.ifBlank { profile.mechanismHint })
                        if (profile.contraindicationsHint.isNotBlank() || contra.isNotBlank()) contraInput.setText(contra.ifBlank { profile.contraindicationsHint })
                        if (profile.interactionsHint.isNotBlank() || inter.isNotBlank()) interInput.setText(inter.ifBlank { profile.interactionsHint })
                        toast("تم الفرز ($queryName): ${profile.categoryName}")
                    }
                }
            }.start()
        }
    }

    private fun extractFdaField(item: JSONObject, key: String): String {
        val arr = item.optJSONArray(key) ?: return ""
        var text = arr.optString(0, "")
            .replace(Regex("(?i)^\\s*\\d+\\s*(INDICATIONS AND USAGE|MECHANISM OF ACTION|CONTRAINDICATIONS|DRUG INTERACTIONS)\\s*"), "")
            .replace("\\s+".toRegex(), " ").trim()
        if (text.length > 480) text = text.take(480) + "..."
        return text
    }

    private fun cleanTranslatedText(raw: String): String =
        raw.replace(Regex("[^\\p{L}\\p{N}\\s.,،؛:()\\-/%←]"), " ").replace(Regex("\\s+"), " ").trim()

    private fun translateArToEn(text: String): String? = translatePair(text, "ar|en")
    private fun translateEnToAr(text: String): String? = translatePair(text, "en|ar")

    private fun translatePair(text: String, pair: String): String? {
        return try {
            val q = URLEncoder.encode(text.take(420), "UTF-8")
            val conn = (URL("https://api.mymemory.translated.net/get?q=$q&langpair=$pair").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"; connectTimeout = 12000; readTimeout = 12000
            }
            if (conn.responseCode == 200) {
                val jsonStr = conn.inputStream.bufferedReader().use { it.readText() }
                conn.disconnect()
                JSONObject(jsonStr).optJSONObject("responseData")?.optString("translatedText", "")?.trim()?.takeIf { it.isNotBlank() }
            } else { conn.disconnect(); null }
        } catch (_: Exception) { null }
    }

    private fun saveEntryAndOpenSortedView() {
        val name = sciNameInput.text.toString().trim()
        if (name.isEmpty()) { toast("الرجاء كتابة الاسم العلمي"); return }
        val profile = matchTreeProfile(name, null)
        val classText = classInput.text.toString().trim().ifBlank { profile.classificationText }
        val catName = if (classText.contains("←")) classText.substringBefore("←").trim().ifBlank { profile.categoryName } else profile.categoryName
        val genName = if (classText.contains("←")) classText.substringAfterLast("←").trim().ifBlank { profile.generationName } else profile.generationName

        val wdb = db.writableDatabase
        var catId = findIdByName(wdb, "categories", catName)
        if (catId == -1L) catId = wdb.insert("categories", null, ContentValues().apply { put("name", catName) })

        val cv = ContentValues().apply {
            put("category_id", catId); put("name", name); put("generation", genName); put("classification", classText)
            put("brands_summary", brandsInput.text.toString().trim()); put("indications", indInput.text.toString().trim())
            put("mechanism", mechInput.text.toString().trim()); put("contraindications", contraInput.text.toString().trim())
            put("interactions", interInput.text.toString().trim()); put("image_path", currentEntryImgPath)
        }
        val existingId = findIdByName(wdb, "scientific_names", name)
        val sciId = if (existingId == -1L) wdb.insert("scientific_names", null, cv)
        else { wdb.update("scientific_names", cv, "id=?", arrayOf(existingId.toString())); existingId }

        sciNameInput.setText(""); classInput.setText(""); brandsInput.setText("")
        indInput.setText(""); mechInput.setText(""); contraInput.setText(""); interInput.setText("")
        currentEntryImgPath = null; sciPreview.setImageDrawable(null)

        selectedCatId = catId; selectedCatName = catName; selectedGenName = genName; selectedSciId = sciId; selectedSciName = name
        val row = getScientificRow(wdb, sciId)
        selectedSciGen = row.generation; selectedSciClass = row.classification; selectedSciBrandsSum = row.brandsSummary
        selectedSciInd = row.indications; selectedSciMech = row.mechanism; selectedSciContra = row.contraindications
        selectedSciInter = row.interactions; selectedSciImg = row.imagePath

        currentLevel = 4; refreshView()
        toast("تم الفرز تحت: $catName ← $genName")
    }

    // ==================== صفحات الشجرة ====================
    private fun loadCategories() {
        val c = db.readableDatabase.rawQuery(
            """SELECT c.id, c.name, COUNT(s.id) as cnt FROM categories c LEFT JOIN scientific_names s ON c.id = s.category_id GROUP BY c.id ORDER BY c.name""", null
        )
        if (c.count == 0) addEmptyHint("لا توجد عائلات بعد.")
        while (c.moveToNext()) {
            val id = c.getLong(0); val name = c.getString(1); val cnt = c.getInt(2)
            val card = makeCard(name, "عدد الأصناف: $cnt", null) { selectedCatId = id; selectedCatName = name; currentLevel = 2; refreshView() }
            if (editMode) addDeleteButton(card) { confirmDelete("حذف ($name)؟") { db.writableDatabase.delete("categories", "id=?", arrayOf(id.toString())); refreshView() } }
            mainContainer.addView(card)
        }
        c.close()
    }

    private fun loadGenerations(catId: Long) {
        val c = db.readableDatabase.rawQuery(
            """SELECT COALESCE(NULLIF(generation, ''), 'عام / غير محدد') as gen, COUNT(*) as cnt FROM scientific_names WHERE category_id = ? GROUP BY gen ORDER BY gen""",
            arrayOf(catId.toString())
        )
        while (c.moveToNext()) {
            val gen = c.getString(0); val cnt = c.getInt(1)
            mainContainer.addView(makeCard(gen, "عدد الأصناف: $cnt", null) { selectedGenName = gen; currentLevel = 3; refreshView() })
        }
        c.close()
    }

    private fun loadScientificByGeneration(catId: Long, genName: String) {
        val c = db.readableDatabase.rawQuery(
            """SELECT id, name, generation, classification, brands_summary, indications, mechanism, contraindications, interactions, image_path
               FROM scientific_names WHERE category_id = ? AND COALESCE(NULLIF(generation, ''), 'عام / غير محدد') = ? ORDER BY name""",
            arrayOf(catId.toString(), genName)
        )
        while (c.moveToNext()) {
            val id = c.getLong(0); val name = c.getString(1); val gen = c.getString(2) ?: ""; val cls = c.getString(3) ?: ""
            val brandsSum = c.getString(4) ?: ""; val ind = c.getString(5) ?: ""; val mech = c.getString(6) ?: ""
            val contra = c.getString(7) ?: ""; val inter = c.getString(8) ?: ""; val img = c.getString(9)
            val card = makeCard(name, if (brandsSum.isNotBlank()) "تجاري: $brandsSum" else cls, img) {
                selectedSciId = id; selectedSciName = name; selectedSciGen = gen; selectedSciClass = cls
                selectedSciBrandsSum = brandsSum; selectedSciInd = ind; selectedSciMech = mech
                selectedSciContra = contra; selectedSciInter = inter; selectedSciImg = img
                currentLevel = 4; refreshView()
            }
            if (editMode) addDeleteButton(card) { confirmDelete("حذف ($name)؟") { db.writableDatabase.delete("scientific_names", "id=?", arrayOf(id.toString())); refreshView() } }
            mainContainer.addView(card)
        }
        c.close()
    }

    private fun addScientificInfoBanner() {
        val banner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = roundBg(cardColor, 20f); setPadding(22, 18, 22, 18)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 14 }
        }
        val topRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, 0, 0, 10) }
        val imgView = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(170, 170).apply { marginEnd = 14 }
            scaleType = ImageView.ScaleType.CENTER_CROP; background = roundBg(imgBgColor, 14f)
            val p = selectedSciImg
            if (p != null && File(p).exists()) setImageBitmap(BitmapFactory.decodeFile(p))
            setOnClickListener {
                if (p != null && File(p).exists()) showImageEditorDialog(selectedSciName, p) { refreshView() }
                else showFetchFromImageDialog(selectedSciName)
            }
        }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) }
        col.addView(TextView(this).apply { text = "🌳 $selectedCatName ← $selectedSciGen"; textSize = 13f; typeface = Typeface.DEFAULT_BOLD; setTextColor(textPrimary) })
        col.addView(TextView(this).apply { text = "💊 الأسماء التجارية: ${selectedSciBrandsSum.ifBlank { "غير مسجلة" }}"; textSize = 13f; setTextColor(accentColor) })
        topRow.addView(imgView); topRow.addView(col); banner.addView(topRow)

        banner.addView(TextView(this).apply { text = "⚙️ آلية العمل: ${selectedSciMech.ifBlank { "غير محددة" }}"; textSize = 13f; setTextColor(accentColor) })
        banner.addView(TextView(this).apply { text = "📋 دواعي الاستخدام: ${selectedSciInd.ifBlank { "غير محددة" }}"; textSize = 13f; setTextColor(textPrimary) })
        banner.addView(TextView(this).apply { text = "⛔ موانع الاستخدام: ${selectedSciContra.ifBlank { "غير محددة" }}"; textSize = 13f; setTextColor(dangerColor) })
        banner.addView(TextView(this).apply { text = "⚠️ التداخلات الدوائية: ${selectedSciInter.ifBlank { "غير محددة" }}"; textSize = 13f; setTextColor(textSecondary) })

        banner.addView(Button(this).apply {
            text = "🌐 جلب / تحديث معلومات الصنف"; textSize = 12f; setTextColor(Color.WHITE); background = roundBg(Color.parseColor("#455A64"), 14f)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = 10 }
            setOnClickListener { showFetchFromImageDialog(selectedSciName) }
        })
        banner.addView(Button(this).apply {
            text = "+ إضافة بديل تجاري بصورة"; textSize = 12f; setTextColor(Color.WHITE); background = roundBg(accentColor, 14f)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = 8 }
            setOnClickListener { showAddBrandDialog() }
        })
        mainContainer.addView(banner)
    }

    private fun showFetchFromImageDialog(defaultName: String) {
        val input = EditText(this).apply { setText(defaultName); hint = "اسم الصنف (عربي أو إنجليزي)" }
        AlertDialog.Builder(this).setTitle("جلب التصنيف والوصف للصنف").setView(input)
            .setPositiveButton("جلب وحفظ") { _, _ ->
                val targetName = input.text.toString().trim().ifBlank { defaultName }
                resolveGenericQuery(targetName) { queryName ->
                    Thread {
                        val profile = matchTreeProfile(queryName, null)
                        val catId = findIdByName(db.writableDatabase, "categories", selectedCatName).takeIf { it != -1L }
                            ?: db.writableDatabase.insert("categories", null, ContentValues().apply { put("name", profile.categoryName) })
                        val cv = ContentValues().apply {
                            put("category_id", catId)
                            put("generation", profile.generationName)
                            put("classification", profile.classificationText)
                            if (profile.mechanismHint.isNotBlank()) put("mechanism", profile.mechanismHint)
                            if (profile.contraindicationsHint.isNotBlank()) put("contraindications", profile.contraindicationsHint)
                            if (profile.interactionsHint.isNotBlank()) put("interactions", profile.interactionsHint)
                        }
                        db.writableDatabase.update("scientific_names", cv, "id=?", arrayOf(selectedSciId.toString()))
                        val row = getScientificRow(db.writableDatabase, selectedSciId)
                        runOnUiThread {
                            selectedCatId = catId; selectedCatName = profile.categoryName
                            selectedSciGen = row.generation; selectedSciClass = row.classification
                            selectedSciMech = row.mechanism; selectedSciContra = row.contraindications; selectedSciInter = row.interactions
                            refreshView(); toast("تم تحديث معلومات $targetName")
                        }
                    }.start()
                }
            }.setNegativeButton("إلغاء", null).show()
    }

    private fun loadBrands(sciId: Long) {
        val c = db.readableDatabase.rawQuery("SELECT id, name, strength, form, notes, image_path FROM brands WHERE sci_id = ? ORDER BY name", arrayOf(sciId.toString()))
        while (c.moveToNext()) {
            val id = c.getLong(0); val name = c.getString(1); val strength = c.getString(2) ?: ""
            val form = c.getString(3) ?: ""; val notes = c.getString(4) ?: ""; val img = c.getString(5)
            val card = makeCard(name, "$strength $form • $notes".trim(), img) {
                if (img != null && File(img).exists()) showImageEditorDialog(name, img) { refreshView() }
            }
            if (editMode) addDeleteButton(card) { confirmDelete("حذف ($name)؟") { db.writableDatabase.delete("brands", "id=?", arrayOf(id.toString())); refreshView() } }
            mainContainer.addView(card)
        }
        c.close()
    }

    private fun showSearchResults(query: String) {
        entryPanel.visibility = View.GONE; backBtn.visibility = View.VISIBLE; headerTitle.text = "نتائج البحث"
        mainContainer.removeAllViews()
        val like = "%$query%"
        val c = db.readableDatabase.rawQuery("""
            SELECT s.id, s.name, s.generation, s.classification, s.brands_summary, s.indications, s.mechanism, s.contraindications, s.interactions, s.image_path, c.id, c.name
            FROM scientific_names s JOIN categories c ON s.category_id = c.id
            WHERE s.name LIKE ? OR s.brands_summary LIKE ? OR s.generation LIKE ? OR s.classification LIKE ? OR s.indications LIKE ? OR s.interactions LIKE ? OR c.name LIKE ?
            ORDER BY c.name, s.generation, s.name
        """, arrayOf(like, like, like, like, like, like, like))
        if (c.count == 0) addEmptyHint("لا توجد نتائج لـ \"$query\"")
        while (c.moveToNext()) {
            val id = c.getLong(0); val name = c.getString(1); val gen = c.getString(2) ?: ""; val cls = c.getString(3) ?: ""
            val brandsSum = c.getString(4) ?: ""; val ind = c.getString(5) ?: ""; val mech = c.getString(6) ?: ""
            val contra = c.getString(7) ?: ""; val inter = c.getString(8) ?: ""; val img = c.getString(9); val catId = c.getLong(10); val catName = c.getString(11)
            mainContainer.addView(makeCard(name, "$catName ← $gen" + if (brandsSum.isNotBlank()) " • $brandsSum" else "", img) {
                selectedCatId = catId; selectedCatName = catName; selectedGenName = gen; selectedSciId = id; selectedSciName = name
                selectedSciGen = gen; selectedSciClass = cls; selectedSciBrandsSum = brandsSum; selectedSciInd = ind
                selectedSciMech = mech; selectedSciContra = contra; selectedSciInter = inter; selectedSciImg = img
                searchBar.setText(""); currentLevel = 4; refreshView()
            })
        }
        c.close()
    }

    // ==================== البدائل والصور والنسخ الاحتياطي ====================
    private fun showAddBrandDialog() {
        imageTargetIsScientific = false; tempBrandImgPath = null
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(28, 18, 28, 12) }
        val nameEt = EditText(this).apply { hint = "الاسم التجاري" }
        val strEt = EditText(this).apply { hint = "التركيز" }
        val formEt = EditText(this).apply { hint = "الشكل الدوائي" }
        val imgView = ImageView(this).apply { layoutParams = LinearLayout.LayoutParams(220, 180).apply { gravity = Gravity.CENTER }; setBackgroundColor(imgBgColor) }
        tempBrandImgView = imgView
        box.addView(nameEt); box.addView(strEt); box.addView(formEt)
        box.addView(Button(this).apply { text = "🖼️ اختيار صورة"; setOnClickListener { startActivityForResult(Intent(Intent.ACTION_PICK, MediaStore.Images.Media.EXTERNAL_CONTENT_URI), REQ_PICK_IMAGE) } })
        box.addView(imgView)
        AlertDialog.Builder(this).setTitle("إضافة بديل تجاري").setView(box)
            .setPositiveButton("حفظ") { _, _ ->
                val bName = nameEt.text.toString().trim()
                if (bName.isEmpty()) return@setPositiveButton
                db.writableDatabase.insert("brands", null, ContentValues().apply {
                    put("sci_id", selectedSciId); put("name", bName); put("strength", strEt.text.toString().trim())
                    put("form", formEt.text.toString().trim()); put("image_path", tempBrandImgPath)
                })
                refreshView()
            }.setNegativeButton("إلغاء", null).show()
    }

    private fun showImageEditorDialog(title: String, path: String, onSaved: () -> Unit) {
        var bmp = BitmapFactory.decodeFile(path) ?: return
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(20, 16, 20, 10) }
        val iv = ImageView(this).apply { layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 520); scaleType = ImageView.ScaleType.FIT_CENTER; setImageBitmap(bmp) }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        row.addView(Button(this).apply { text = "↻ 90°"; setOnClickListener { bmp = transform(bmp, 90f); iv.setImageBitmap(bmp) } })
        row.addView(Button(this).apply { text = "⇄ قلب"; setOnClickListener { bmp = transform(bmp, 0f, true); iv.setImageBitmap(bmp) } })
        row.addView(Button(this).apply { text = "🌐 جلب معلومات"; setOnClickListener { showFetchFromImageDialog(title) } })
        row.addView(Button(this).apply {
            text = "📤"
            setOnClickListener {
                val uri = FileProvider.getUriForFile(this@MainActivity, "$packageName.fileprovider", File(path))
                startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                    type = "image/jpeg"; putExtra(Intent.EXTRA_STREAM, uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }, "مشاركة"))
            }
        })
        box.addView(iv); box.addView(row)
        AlertDialog.Builder(this).setTitle(title).setView(box)
            .setPositiveButton("حفظ") { _, _ -> FileOutputStream(File(path)).use { bmp.compress(Bitmap.CompressFormat.JPEG, 80, it) }; onSaved() }
            .setNegativeButton("إغلاق", null).show()
    }

    private fun transform(src: Bitmap, deg: Float, flipX: Boolean = false): Bitmap =
        Bitmap.createBitmap(src, 0, 0, src.width, src.height, Matrix().apply { if (deg != 0f) postRotate(deg); if (flipX) postScale(-1f, 1f) }, true)

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data == null) return
        when (requestCode) {
            REQ_IMPORT_JSON -> data.data?.let { importCatalogFromUri(it) }
            REQ_CAMERA, REQ_PICK_IMAGE -> {
                val bmp: Bitmap? = when (requestCode) {
                    REQ_CAMERA -> data.extras?.get("data") as? Bitmap
                    else -> data.data?.let { uri -> contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) } }
                }
                bmp?.let {
                    val file = File(filesDir, "med_${System.currentTimeMillis()}.jpg")
                    FileOutputStream(file).use { out -> it.compress(Bitmap.CompressFormat.JPEG, 80, out) }
                    if (imageTargetIsScientific) { currentEntryImgPath = file.absolutePath; sciPreview.setImageBitmap(it) }
                    else { tempBrandImgPath = file.absolutePath; tempBrandImgView?.setImageBitmap(it) }
                }
            }
        }
    }

    private fun showDataMenuDialog() {
        AlertDialog.Builder(this).setTitle("النسخ الاحتياطي والاستيراد")
            .setItems(arrayOf("تصدير JSON إلى Downloads", "استيراد JSON")) { _, which ->
                if (which == 0) exportBackupToDownloads()
                else startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type = "*/*" }, REQ_IMPORT_JSON)
            }.show()
    }

    private fun exportBackupToDownloads() {
        try {
            val root = JSONObject(); val cats = JSONArray()
            val c1 = db.readableDatabase.rawQuery("SELECT id, name FROM categories", null)
            while (c1.moveToNext()) {
                val catObj = JSONObject().put("name", c1.getString(1)); val scis = JSONArray()
                val c2 = db.readableDatabase.rawQuery(
                    "SELECT name, generation, classification, brands_summary, indications, mechanism, contraindications, interactions FROM scientific_names WHERE category_id=?",
                    arrayOf(c1.getLong(0).toString())
                )
                while (c2.moveToNext()) {
                    scis.put(JSONObject().put("name", c2.getString(0)).put("generation", c2.getString(1) ?: "")
                        .put("classification", c2.getString(2) ?: "").put("brands_summary", c2.getString(3) ?: "")
                        .put("indications", c2.getString(4) ?: "").put("mechanism", c2.getString(5) ?: "")
                        .put("contraindications", c2.getString(6) ?: "").put("interactions", c2.getString(7) ?: ""))
                }
                c2.close(); cats.put(catObj.put("scientific_names", scis))
            }
            c1.close()
            val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
            val file = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "med_backup_$stamp.json")
            file.writeText(root.put("categories", cats).toString(2)); toast("تم الحفظ: ${file.name}")
        } catch (e: Exception) { toast("فشل التصدير: ${e.message}") }
    }

    private fun importCatalogFromUri(uri: Uri) {
        try {
            val raw = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: return
            val cats = JSONObject(raw).optJSONArray("categories") ?: return
            val wdb = db.writableDatabase; wdb.beginTransaction()
            try {
                for (i in 0 until cats.length()) {
                    val catObj = cats.getJSONObject(i); val catName = catObj.optString("name", "").trim()
                    if (catName.isEmpty()) continue
                    var catId = findIdByName(wdb, "categories", catName)
                    if (catId == -1L) catId = wdb.insert("categories", null, ContentValues().apply { put("name", catName) })
                    val scis = catObj.optJSONArray("scientific_names") ?: continue
                    for (j in 0 until scis.length()) {
                        val s = scis.getJSONObject(j); val sName = s.optString("name", "").trim()
                        if (sName.isEmpty() || findIdByName(wdb, "scientific_names", sName) != -1L) continue
                        wdb.insert("scientific_names", null, ContentValues().apply {
                            put("category_id", catId); put("name", sName); put("generation", s.optString("generation", "عام / غير محدد"))
                            put("classification", s.optString("classification", "")); put("brands_summary", s.optString("brands_summary", ""))
                            put("indications", s.optString("indications", "")); put("mechanism", s.optString("mechanism", ""))
                            put("contraindications", s.optString("contraindications", "")); put("interactions", s.optString("interactions", ""))
                        })
                    }
                }
                wdb.setTransactionSuccessful()
            } finally { wdb.endTransaction() }
            toast("تم الاستيراد بنجاح"); currentLevel = 1; refreshView()
        } catch (_: Exception) { toast("فشل الاستيراد") }
    }

    private fun findIdByName(db: SQLiteDatabase, table: String, name: String): Long =
        db.rawQuery("SELECT id FROM $table WHERE LOWER(name)=LOWER(?) LIMIT 1", arrayOf(name)).use { if (it.moveToFirst()) it.getLong(0) else -1L }

    private fun getScientificRow(db: SQLiteDatabase, id: Long): SciInfoRow =
        db.rawQuery("SELECT generation, classification, brands_summary, indications, mechanism, contraindications, interactions, image_path FROM scientific_names WHERE id=? LIMIT 1", arrayOf(id.toString())).use {
            if (it.moveToFirst()) SciInfoRow(it.getString(0) ?: "", it.getString(1) ?: "", it.getString(2) ?: "", it.getString(3) ?: "", it.getString(4) ?: "", it.getString(5) ?: "", it.getString(6) ?: "", it.getString(7))
            else SciInfoRow("", "", "", "", "", "", "", null)
        }

    private fun makeCard(title: String, subtitle: String, imgPath: String?, onClick: () -> Unit): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; background = roundBg(cardColor, 20f); setPadding(20, 16, 20, 16)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 10 }
            setOnClickListener { onClick() }
        }
        if (imgPath != null) {
            card.addView(ImageView(this).apply {
                layoutParams = LinearLayout.LayoutParams(105, 105).apply { marginEnd = 14 }; scaleType = ImageView.ScaleType.CENTER_CROP; background = roundBg(imgBgColor, 12f)
                if (File(imgPath).exists()) setImageBitmap(BitmapFactory.decodeFile(imgPath))
            })
        }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) }
        col.addView(TextView(this).apply { text = title; textSize = 16f; typeface = Typeface.DEFAULT_BOLD; setTextColor(textPrimary) })
        col.addView(TextView(this).apply { text = subtitle; textSize = 13f; setTextColor(textSecondary) })
        card.addView(col); return card
    }

    private fun addDeleteButton(card: LinearLayout, onDelete: () -> Unit) {
        card.addView(Button(this).apply { text = "حذف"; textSize = 12f; setTextColor(Color.WHITE); background = roundBg(dangerColor, 14f); setOnClickListener { onDelete() } })
    }

    private fun addEmptyHint(msg: String) {
        mainContainer.addView(TextView(this).apply { text = msg; setTextColor(textSecondary); textSize = 14f; gravity = Gravity.CENTER; setPadding(20, 40, 20, 20) })
    }

    private fun confirmDelete(msg: String, onYes: () -> Unit) {
        AlertDialog.Builder(this).setTitle("تأكيد الحذف").setMessage(msg).setPositiveButton("نعم") { _, _ -> onYes() }.setNegativeButton("إلغاء", null).show()
    }

    private fun roundBg(color: Int, radius: Float): GradientDrawable = GradientDrawable().apply { setColor(color); cornerRadius = radius }
    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
}
