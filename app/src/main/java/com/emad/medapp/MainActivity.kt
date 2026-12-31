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
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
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
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.*

// ==================== 1. قاعدة البيانات المحلية (SQLite) ====================
class MedDbHelper(context: Context) : SQLiteOpenHelper(context, "med_catalog.db", null, 7) {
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
                family TEXT DEFAULT '',
                drug_group TEXT DEFAULT '',
                generation TEXT DEFAULT 'عام / غير محدد',
                classification TEXT DEFAULT '',
                brands_summary TEXT DEFAULT '',
                description TEXT DEFAULT '',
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
        if (oldVersion < 7) {
            db.execSQL("ALTER TABLE scientific_names ADD COLUMN family TEXT DEFAULT ''")
            db.execSQL("ALTER TABLE scientific_names ADD COLUMN drug_group TEXT DEFAULT ''")
            db.execSQL("ALTER TABLE scientific_names ADD COLUMN description TEXT DEFAULT ''")
        }
    }

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
    }
}

private data class SciInfoRow(
    val family: String,
    val drugGroup: String,
    val generation: String,
    val classification: String,
    val brandsSummary: String,
    val description: String,
    val indications: String,
    val mechanism: String,
    val contraindications: String,
    val interactions: String,
    val imagePath: String?
)

private data class DrugTreeProfile(
    val categoryName: String,
    val familyName: String,
    val groupName: String,
    val generationName: String,
    val classificationText: String,
    val descriptionHint: String,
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

    // حقول الصفحة الأولى الكاملة
    private lateinit var entryPanel: LinearLayout
    private lateinit var sciNameInput: EditText
    private lateinit var fetchBtn: Button
    private lateinit var familyInput: EditText
    private lateinit var groupInput: EditText
    private lateinit var genInput: EditText
    private lateinit var classInput: EditText
    private lateinit var brandsInput: EditText
    private lateinit var descInput: EditText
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
    private var selectedSciFamily = ""
    private var selectedSciGroup = ""
    private var selectedSciGen = ""
    private var selectedSciClass = ""
    private var selectedSciBrandsSum = ""
    private var selectedSciDesc = ""
    private var selectedSciInd = ""
    private var selectedSciMech = ""
    private var selectedSciContra = ""
    private var selectedSciInter = ""
    private var selectedSciImg: String? = null

    private var detailFontSizeSp = 14f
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
        "اموكساسلين" to "Amoxicillin", "أموكساسلين" to "Amoxicillin",
        "اموكسيسيلين" to "Amoxicillin", "أموكسيسيلين" to "Amoxicillin",
        "اوجمنتين" to "Amoxicillin", "باراسيتامول" to "Acetaminophen",
        "اسيتامينوفين" to "Acetaminophen", "ايبوبروفين" to "Ibuprofen",
        "إيبوبروفين" to "Ibuprofen", "ازيثرومايسين" to "Azithromycin",
        "أزيثرومايسين" to "Azithromycin", "سيبروفلوكساسين" to "Ciprofloxacin",
        "مترونيدازول" to "Metronidazole", "اوميبرازول" to "Omeprazole",
        "أوميبرازول" to "Omeprazole", "ديكلوفيناك" to "Diclofenac",
        "سيفكسيم" to "Cefixime", "سيفالكسين" to "Cephalexin",
        "سيفترياكسون" to "Ceftriaxone", "ميتفورمين" to "Metformin",
        "جلبنكلاميد" to "Glyburide", "غلبنكلاميد" to "Glyburide",
        "غليبنكلاميد" to "Glyburide", "غليبوريد" to "Glyburide",
        "جليبنكلاميد" to "Glyburide", "جليبورايد" to "Glyburide",
        "جليميبرايد" to "Glimepiride", "أتورفاستاتين" to "Atorvastatin",
        "اتورفاستاتين" to "Atorvastatin", "روزوفاستاتين" to "Rosuvastatin",
        "روسيوفاستاتين" to "Rosuvastatin", "تيزانيدين" to "Tizanidine",
        "سيردالود" to "Tizanidine", "كولونازيبام" to "Clonazepam",
        "كلونازيبام" to "Clonazepam", "كلونيل" to "Clonazepam",
        "اتينولول" to "Atenolol", "أتينولول" to "Atenolol",
        "لوسارتان" to "Losartan", "أملوديبين" to "Amlodipine",
        "أسبرين" to "Aspirin", "كلوبيدوغريل" to "Clopidogrel",
        "ليفوثيروكسين" to "Levothyroxine", "أولتروكس" to "Levothyroxine",
        "سيتيريزين" to "Cetirizine", "لوراتادين" to "Loratadine",
        "بانتوبرازول" to "Pantoprazole"
    )

    private val ocrStopWords = setOf(
        "helloworld", "lipid", "lipids", "tablet", "tablets", "film", "coated", "capsule",
        "capsules", "mg", "ml", "mcg", "oral", "for", "the", "and", "with",
        "pack", "box", "strip", "pharma", "pharmaceutical", "pharmaceuticals",
        "labs", "laboratories", "company", "co", "ltd", "sandoz", "medica"
    )

    private val treeProfiles = mapOf(
        "rosuvastatin" to DrugTreeProfile(
            categoryName = "القلب والأوعية",
            familyName = "خافضات الكوليسترول",
            groupName = "الستاتينات (Statins)",
            generationName = "الجيل الحديث",
            classificationText = "القلب والأوعية ← الستاتينات ← روزوفاستاتين",
            descriptionHint = "خافض للكوليسترول والدهون الثلاثية للوقاية من أمراض القلب والأوعية.",
            mechanismHint = "يثبّط إنزيم HMG-CoA reductase في الكبد فيقلل تصنيع الكوليسترول ويزيد إزالة LDL.",
            contraindicationsHint = "أمراض الكبد النشطة، الحمل والرضاعة، فرط التحسس للدواء.",
            interactionsHint = "سيكلوسبورين، وارفارين، جمفبروزيل، مضادات الحموضة المحتوية على ألمنيوم/مغنيسيوم."
        ),
        "atorvastatin" to DrugTreeProfile(
            categoryName = "القلب والأوعية",
            familyName = "خافضات الكوليسترول",
            groupName = "الستاتينات (Statins)",
            generationName = "الخط الأول",
            classificationText = "القلب والأوعية ← الستاتينات ← أتورفاستاتين",
            descriptionHint = "خافض للكوليسترول للوقاية الأولية والثانوية من الجلطات.",
            mechanismHint = "يثبّط إنزيم HMG-CoA reductase في الكبد.",
            contraindicationsHint = "أمراض الكبد النشطة، الحمل والرضاعة.",
            interactionsHint = "كلاريثروميسين، سيكلوسبورين، جريب فروت بكميات كبيرة، ديجوكسين."
        ),
        "tizanidine" to DrugTreeProfile(
            categoryName = "الجهاز العصبي والألم",
            familyName = "مرخيات العضلات",
            groupName = "ناهضات ألفا-2 المركزية",
            generationName = "الجيل الحديث",
            classificationText = "الجهاز العصبي ← مرخيات العضلات ← تيزانيدين",
            descriptionHint = "مرخٍ للعضلات الهيكلية لتخفيف التشنج العضلي.",
            mechanismHint = "ينشّط مستقبلات ألفا-2 الأدرينالية في الحبل الشوكي فيقلل إطلاق النواقل المنشطة للتشنج.",
            contraindicationsHint = "الاستخدام المتزامن مع فلوفوكسامين أو سيبروفلوكساسين، القصور الكبدي الواضح.",
            interactionsHint = "مثبطات CYP1A2، خافضات الضغط، المهدئات والكحول."
        ),
        "clonazepam" to DrugTreeProfile(
            categoryName = "الجهاز العصبي والألم",
            familyName = "مضادات الاختلاج والمهدئات",
            groupName = "البنزوديازيبينات",
            generationName = "طويل المفعول",
            classificationText = "الجهاز العصبي ← بنزوديازيبينات ← كلونازيبام",
            descriptionHint = "يُستخدم للصرع وبعض اضطرابات الهلع تحت إشراف طبي.",
            mechanismHint = "يعزّز تأثير GABA المثبّط في الجهاز العصبي المركزي.",
            contraindicationsHint = "الزرق ضيق الزاوية الحاد، القصور التنفسي الشديد، الوهن العضلي الشديد.",
            interactionsHint = "الأفيونيات، المهدئات، مضادات الفطريات الأزولية."
        ),
        "atenolol" to DrugTreeProfile(
            categoryName = "القلب والأوعية",
            familyName = "خافضات الضغط والقلب",
            groupName = "حاصرات مستقبلات بيتا (Beta-Blockers)",
            generationName = "الجيل الثاني (انتقائي لبيتا-1)",
            classificationText = "القلب والأوعية ← حاصرات بيتا ← أتينولول",
            descriptionHint = "حاصر انتقائي لمستقبلات بيتا-1 لعلاج ارتفاع الضغط والذبحة الصدرية.",
            mechanismHint = "يقلل سرعة القلب والنتائج القلبية عبر حصر مستقبلات بيتا-1.",
            contraindicationsHint = "بطء القلب الشديد، حصار القلب، الصدمة القلبية، الربو غير المنضبط.",
            interactionsHint = "فيراباميل، ديلتيازيم، إنسولين، مضادات الالتهاب غير الستيرويدية."
        ),
        "glyburide" to DrugTreeProfile(
            categoryName = "أدوية السكري والأيض",
            familyName = "خافضات السكر الفموية",
            groupName = "السلفونيل يوريا (Sulfonylureas)",
            generationName = "الجيل الثاني",
            classificationText = "أدوية السكري ← سلفونيل يوريا ← الجيل الثاني (Glyburide)",
            descriptionHint = "خافض للسكر من فئة السلفونيل يوريا يُستخدم لعلاج السكري من النوع الثاني.",
            mechanismHint = "يحفّز خلايا بيتا في البنكرياس على إفراز الأنسولين عبر إغلاق قنوات البوتاسيوم المعتمدة على ATP.",
            contraindicationsHint = "السكري من النوع الأول، الحماض الكيتوني السكري، فرط التحسس للسلفونيل يوريا، القصور الكبدي أو الكلوي الشديد.",
            interactionsHint = "مضادات الفطريات الأزولية، كلاريثروميسين، وارفارين، حاصرات بيتا (قد تخفي أعراض هبوط السكر)."
        ),
        "glimepiride" to DrugTreeProfile(
            categoryName = "أدوية السكري والأيض",
            familyName = "خافضات السكر الفموية",
            groupName = "السلفونيل يوريا (Sulfonylureas)",
            generationName = "الجيل الثالث",
            classificationText = "أدوية السكري ← سلفونيل يوريا ← الجيل الثالث (Glimepiride)",
            descriptionHint = "خافض للسكر فموي طويل المفعول لعلاج السكري من النوع الثاني.",
            mechanismHint = "يزيد إفراز الأنسولين من البنكرياس ويحسّن حساسية الأنسجة المحيطية للأنسولين.",
            contraindicationsHint = "السكري من النوع الأول، الحماض الكيتوني السكري، فرط التحسس للسلفونيل يوريا.",
            interactionsHint = "فلوكونازول، مضادات الالتهاب غير الستيرويدية، وارفارين، إنسولين."
        ),
        "amoxicillin" to DrugTreeProfile(
            categoryName = "مضادات البكتيريا",
            familyName = "بيتا لاكتام",
            groupName = "البنسلينات الأمينية",
            generationName = "الجيل المطوّر",
            classificationText = "مضادات البكتيريا ← بيتا لاكتام ← بنسلينات أمينية ← الجيل المطوّر",
            descriptionHint = "مضاد حيوي واسع الطيف من عائلة البنسلينات يُستخدم لعلاج الالتهابات البكتيرية المتنوعة.",
            mechanismHint = "يرتبط ببروتينات رابطة للبنسلين (PBPs) فيمنع بناء جدار الخلية البكتيرية؛ ومع الكلافولانات يثبّط إنزيمات بيتا-لاكتاماز.",
            contraindicationsHint = "فرط تحسس شديد سابق للبنسلينات أو بيتا-لاكتام، أو يرقان ركودي/خلل كبدي سابق مرتبط بالكلافولانات.",
            interactionsHint = "ميثوتريكسات، وارفارين/مميعات الدم، ألوبيورينول، بروبينيسيد."
        ),
        "metformin" to DrugTreeProfile(
            categoryName = "أدوية السكري والأيض",
            familyName = "خافضات السكر الفموية",
            groupName = "البيجوانيدات",
            generationName = "الخط الأول",
            classificationText = "أدوية السكري ← بيجوانيدات ← ميتفورمين",
            descriptionHint = "دواء أساسي لعلاج السكري من النوع الثاني وتحسين الاستجابة للأنسولين.",
            mechanismHint = "يقلل إنتاج الجلوكوز في الكبد ويحسّن حساسية الأنسجة للأنسولين.",
            contraindicationsHint = "قصور كلوي شديد، حماض استقلابي أو كيتوني سكري، قصور كبدي أو قلبي حاد.",
            interactionsHint = "المواد الظليلة اليودية، الكحول، بعض مدرات البول."
        ),
        "azithromycin" to DrugTreeProfile(
            categoryName = "مضادات البكتيريا",
            familyName = "الماكروليدات",
            groupName = "الأزاليدات",
            generationName = "الجيل الثاني",
            classificationText = "مضادات البكتيريا ← ماكروليدات ← أزاليدات (الجيل 2)",
            descriptionHint = "مضاد حيوي طويل المفعول للتنفس والجلد وبعض العدوى المنقولة.",
            mechanismHint = "يرتبط بالوحدة الريبوسومية 50S فيثبّط تصنيع البروتين البكتيري.",
            contraindicationsHint = "يرقان ركودي/خلل كبدي سابق معه، أو إطالة QT شديدة.",
            interactionsHint = "أدوية مطيلة لـ QT، ديجوكسين، وارفارين، مضادات الحموضة."
        ),
        "ibuprofen" to DrugTreeProfile(
            categoryName = "الجهاز العصبي والألم",
            familyName = "مضادات الالتهاب غير الستيرويدية",
            groupName = "مشتقات حمض البروبيونيك",
            generationName = "NSAIDs تقليدية",
            classificationText = "مسكنات ومضادات التهاب ← NSAIDs ← حمض البروبيونيك",
            descriptionHint = "مسكن وخافض حرارة ومضاد للالتهاب.",
            mechanismHint = "يثبّط إنزيمي COX-1 و COX-2 فيقلل إنتاج البروستاجلاندين.",
            contraindicationsHint = "قرحة أو نزف هضمي نشط، قصور كلوي أو قلبي شديد، ربو مرتبط بـ NSAIDs.",
            interactionsHint = "مميعات الدم، أسبرين، مثبطات ACE ومدرات البول، ليثيوم، ميثوتريكسات."
        ),
        "omeprazole" to DrugTreeProfile(
            categoryName = "الجهاز الهضمي",
            familyName = "أدوية الحموضة والقرحة",
            groupName = "مثبطات مضخة البروتون",
            generationName = "PPIs — الجيل الأول",
            classificationText = "الجهاز الهضمي ← مثبطات مضخة البروتون ← أوميبرازول",
            descriptionHint = "يقلل إفراز حمض المعدة لعلاج القرحة والارتجاع المريئي.",
            mechanismHint = "يرتبط بشكل غير عكسي بمضخة H+/K+-ATPase في الخلايا الجدارية للمعدة.",
            contraindicationsHint = "فرط تحسس لمثبطات مضخة البروتون.",
            interactionsHint = "كلوبيدوغريل، ميثوتريكسات، أدوية تعتمد على حموضة المعدة."
        )
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        db = MedDbHelper(this)
        val prefs = getSharedPreferences("med_prefs", Context.MODE_PRIVATE)
        isDarkMode = prefs.getBoolean("dark_mode", true)
        detailFontSizeSp = prefs.getFloat("detail_font_sp", 14f)

        rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 20, 20, 18)
        }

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

        topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, 8)
        }
        backBtn = Button(this).apply {
            text = "◀"; textSize = 13f; minWidth = 0; minimumWidth = 0; setPadding(14, 8, 14, 8)
            visibility = View.GONE; setOnClickListener { goBack() }
        }
        headerTitle = TextView(this).apply {
            text = "إضافة وجلب"; textSize = 15f; typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = 6; marginEnd = 6
            }
        }
        catalogBtn = Button(this).apply {
            text = "🌳 الشجرة"; textSize = 12f; minWidth = 0; minimumWidth = 0; setPadding(12, 8, 12, 8)
            setOnClickListener { searchBar.setText(""); currentLevel = 1; refreshView() }
        }
        themeBtn = Button(this).apply {
            text = "☀️"; textSize = 12f; minWidth = 0; minimumWidth = 0; setPadding(12, 8, 12, 8)
            setOnClickListener {
                isDarkMode = !isDarkMode
                getSharedPreferences("med_prefs", Context.MODE_PRIVATE).edit().putBoolean("dark_mode", isDarkMode).apply()
                applyTheme()
            }
        }
        editToggleBtn = ToggleButton(this).apply {
            textOff = "🔒"; textOn = "🔓"; text = "🔒"; textSize = 12f; minWidth = 0; minimumWidth = 0; setPadding(10, 8, 10, 8)
            setOnCheckedChangeListener { _, isChecked -> editMode = isChecked; refreshView() }
        }
        topBar.addView(backBtn); topBar.addView(headerTitle); topBar.addView(catalogBtn); topBar.addView(themeBtn); topBar.addView(editToggleBtn)
        rootLayout.addView(topBar)

        searchBar = EditText(this).apply {
            hint = "🔍 ابحث بالاسم العلمي، التجاري، العائلة، المجموعة، أو الجيل..."
            maxLines = 1; setPadding(22, 14, 22, 14)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 10 }
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) {
                    val q = s?.toString()?.trim() ?: ""
                    if (q.isNotEmpty()) showSearchResults(q) else refreshView()
                }
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            })
        }
        rootLayout.addView(searchBar)

        scrollView = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        val contentHolder = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        entryPanel = buildEntryPanel()
        mainContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        contentHolder.addView(entryPanel); contentHolder.addView(mainContainer)
        scrollView.addView(contentHolder); rootLayout.addView(scrollView)

        setContentView(rootLayout)
        applyTheme()
        handleIncomingSharedImage(intent)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingSharedImage(intent)
    }

    private fun buildEntryPanel(): LinearLayout {
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(16, 16, 16, 16) }
        sciNameInput = EditText(this).apply { hint = "الاسم العلمي (عربي أو إنجليزي)"; setPadding(14, 14, 14, 14) }
        fetchBtn = Button(this).apply {
            text = "🌐 جلب تلقائي كامل (الشجرة + الوصف + التداخلات)"
            setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = 8; bottomMargin = 10 }
            setOnClickListener {
                val name = sciNameInput.text.toString().trim()
                if (name.isEmpty()) {
                    val img = currentEntryImgPath
                    if (img != null && File(img).exists()) {
                        recognizeTextFromImageOnline(File(img)) { showRecognizedNameDialog(it) }
                    } else {
                        toast("اكتب الاسم العلمي أو اختر صورة الصنف")
                    }
                    return@setOnClickListener
                }
                fetchAndClassify(name)
            }
        }
        familyInput = EditText(this).apply { hint = "العائلة (مثال: بيتا لاكتام)"; setPadding(14, 12, 14, 12) }
        groupInput = EditText(this).apply { hint = "المجموعة (مثال: البنسلينات الأمينية)"; setPadding(14, 12, 14, 12) }
        genInput = EditText(this).apply { hint = "الجيل (مثال: الجيل المطوّر / الجيل 3)"; setPadding(14, 12, 14, 12) }
        classInput = EditText(this).apply { hint = "مسار التصنيف الكامل"; setPadding(14, 12, 14, 12) }
        brandsInput = EditText(this).apply { hint = "الأسماء التجارية (تُضاف وتُدمج دون استبدال)"; setPadding(14, 12, 14, 12) }
        descInput = EditText(this).apply { hint = "الوصف العام للصنف"; setPadding(14, 12, 14, 12) }
        indInput = EditText(this).apply { hint = "دواعي الاستخدام"; setPadding(14, 12, 14, 12) }
        mechInput = EditText(this).apply { hint = "آلية العمل (كيف يشتغل الدواء)"; setPadding(14, 12, 14, 12) }
        contraInput = EditText(this).apply { hint = "موانع الاستخدام"; setPadding(14, 12, 14, 12) }
        interInput = EditText(this).apply { hint = "التداخلات الدوائية"; setPadding(14, 12, 14, 12) }

        sciPreview = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(260, 190).apply {
                gravity = Gravity.CENTER; topMargin = 12; bottomMargin = 8
            }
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
            setOnClickListener {
                imageTargetIsScientific = true
                startActivityForResult(Intent(MediaStore.ACTION_IMAGE_CAPTURE), REQ_CAMERA)
            }
        })
        imgRow.addView(Button(this).apply {
            text = "🖼️ صورة"
            setOnClickListener {
                imageTargetIsScientific = true
                startActivityForResult(Intent(Intent.ACTION_PICK, MediaStore.Images.Media.EXTERNAL_CONTENT_URI), REQ_PICK_IMAGE)
            }
        })
        imgRow.addView(Button(this).apply {
            text = "✖"
            setOnClickListener { currentEntryImgPath = null; sciPreview.setImageDrawable(null) }
        })

        val bottomRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = 14 }
        }
        saveEntryBtn = Button(this).apply {
            text = "💾 حفظ وفتح الشجرة"; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.3f).apply { marginEnd = 10 }
            setOnClickListener { saveEntryAndOpenSortedView() }
        }
        backupBtn = Button(this).apply {
            text = "📦 JSON"; layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.7f)
            setOnClickListener { showDataMenuDialog() }
        }
        bottomRow.addView(saveEntryBtn); bottomRow.addView(backupBtn)

        for (v in listOf(
            sciNameInput, fetchBtn, familyInput, groupInput, genInput,
            classInput, brandsInput, descInput, indInput, mechInput,
            contraInput, interInput, sciPreview, imgRow, bottomRow
        )) panel.addView(v)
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
        for (b in listOf(backBtn, catalogBtn, themeBtn, editToggleBtn, backupBtn)) {
            b.setTextColor(textPrimary); b.background = roundBg(cardColor, 16f)
        }
        headerTitle.setTextColor(textPrimary)
        searchBar.setTextColor(textPrimary); searchBar.setHintTextColor(textSecondary); searchBar.background = roundBg(cardColor, 18f)
        entryPanel.background = roundBg(cardColor, 20f)
        for (et in listOf(
            sciNameInput, familyInput, groupInput, genInput, classInput,
            brandsInput, descInput, indInput, mechInput, contraInput, interInput
        )) { et.setTextColor(textPrimary); et.setHintTextColor(textSecondary) }
        sciPreview.setBackgroundColor(imgBgColor)
        fetchBtn.background = roundBg(Color.parseColor("#455A64"), 16f)
        saveEntryBtn.background = roundBg(accentColor, 16f)
        refreshView()
    }

    private fun refreshView() {
        mainContainer.removeAllViews()
        if (searchBar.text?.toString()?.trim()?.isNotEmpty() == true) {
            entryPanel.visibility = View.GONE; backBtn.visibility = View.VISIBLE; headerTitle.text = "نتائج البحث"; return
        }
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

    // ==================== إدارة الأسماء التجارية دون استبدال ====================
    private fun splitBrandNames(raw: String): List<String> =
        raw.split(Regex("[,،؛\\n]+"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }

    private fun ensureBrandRecord(wdb: SQLiteDatabase, sciId: Long, brandName: String, strength: String = "", form: String = "", notes: String = "", imagePath: String? = null) {
        val cleanName = brandName.trim()
        if (cleanName.isEmpty()) return
        val exists = wdb.rawQuery(
            "SELECT id, image_path FROM brands WHERE sci_id=? AND LOWER(name)=LOWER(?) LIMIT 1",
            arrayOf(sciId.toString(), cleanName)
        ).use { cursor ->
            if (cursor.moveToFirst()) {
                val id = cursor.getLong(0)
                val oldImg = cursor.getString(1)
                if (imagePath != null && oldImg.isNullOrBlank()) {
                    wdb.update("brands", ContentValues().apply { put("image_path", imagePath) }, "id=?", arrayOf(id.toString()))
                }
                true
            } else false
        }
        if (!exists) {
            wdb.insert("brands", null, ContentValues().apply {
                put("sci_id", sciId)
                put("name", cleanName)
                put("strength", strength)
                put("form", form)
                put("notes", notes)
                put("image_path", imagePath)
            })
        }
    }

    private fun syncBrandsSummary(wdb: SQLiteDatabase, sciId: Long, extraSummary: String = ""): String {
        val ordered = LinkedHashSet<String>()
        val existingSummary = wdb.rawQuery(
            "SELECT COALESCE(brands_summary, '') FROM scientific_names WHERE id=? LIMIT 1",
            arrayOf(sciId.toString())
        ).use { if (it.moveToFirst()) it.getString(0) else "" }
        splitBrandNames(existingSummary).forEach { ordered.add(it) }

        val brandCursor = wdb.rawQuery(
            "SELECT name FROM brands WHERE sci_id=? ORDER BY id ASC",
            arrayOf(sciId.toString())
        )
        while (brandCursor.moveToNext()) {
            val b = brandCursor.getString(0)?.trim().orEmpty()
            if (b.isNotEmpty()) ordered.add(b)
        }
        brandCursor.close()

        splitBrandNames(extraSummary).forEach { ordered.add(it) }
        val merged = ordered.joinToString("، ")
        wdb.update(
            "scientific_names",
            ContentValues().apply { put("brands_summary", merged) },
            "id=?",
            arrayOf(sciId.toString())
        )
        return merged
    }

    // ==================== إعادة الصنف للتعديل + استقبال صور المشاركة ====================
    private fun editCurrentScientificInEntryPanel() {
        val row = getScientificRow(db.readableDatabase, selectedSciId)
        sciNameInput.setText(selectedSciName)
        familyInput.setText(row.family.ifBlank { selectedCatName })
        groupInput.setText(row.drugGroup)
        genInput.setText(row.generation)
        classInput.setText(row.classification)
        brandsInput.setText(row.brandsSummary)
        descInput.setText(row.description)
        indInput.setText(row.indications)
        mechInput.setText(row.mechanism)
        contraInput.setText(row.contraindications)
        interInput.setText(row.interactions)
        currentEntryImgPath = row.imagePath
        if (row.imagePath != null && File(row.imagePath).exists()) {
            sciPreview.setImageBitmap(BitmapFactory.decodeFile(row.imagePath))
        } else {
            sciPreview.setImageDrawable(null)
        }
        searchBar.setText("")
        currentLevel = 0
        refreshView()
        toast("تم نقل بيانات ($selectedSciName) للتعديل")
    }

    private fun handleIncomingSharedImage(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        val uri = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM) ?: return
        val file = File(filesDir, "shared_brand_${System.currentTimeMillis()}.jpg")
        val ok = try {
            contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(file).use { out -> input.copyTo(out) }
            }
            file.exists() && file.length() > 0L
        } catch (_: Exception) { false }
        if (!ok) { toast("تعذر قراءة الصورة المشاركة"); return }

        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(28, 18, 28, 12) }
        val sciEt = EditText(this).apply { hint = "الاسم العلمي (مثال: كولونازيبام)" }
        val brandEt = EditText(this).apply { hint = "الاسم التجاري الجديد (مثال: ريفوتريل)" }
        val strEt = EditText(this).apply { hint = "التركيز / الشكل (اختياري)" }
        val iv = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(240, 180).apply { gravity = Gravity.CENTER; topMargin = 10 }
            scaleType = ImageView.ScaleType.FIT_CENTER
            setImageBitmap(BitmapFactory.decodeFile(file.absolutePath))
        }
        box.addView(sciEt); box.addView(brandEt); box.addView(strEt); box.addView(iv)

        AlertDialog.Builder(this)
            .setTitle("حفظ صورة بديل تجاري حسب الاسم العلمي")
            .setView(box)
            .setPositiveButton("حفظ في مكانه") { _, _ ->
                val sciName = sciEt.text.toString().trim()
                if (sciName.isEmpty()) { toast("اكتب الاسم العلمي أولاً"); return@setPositiveButton }
                val brandName = brandEt.text.toString().trim().ifBlank { "بديل تجاري" }
                val strength = strEt.text.toString().trim()

                val wdb = db.writableDatabase
                var sciId = findIdByName(wdb, "scientific_names", sciName)
                var catId: Long
                var catName = "أصناف متنوعة"
                var genName = "عام / غير محدد"

                if (sciId == -1L) {
                    val profile = matchTreeProfile(sciName, null)
                    catName = profile.categoryName
                    genName = profile.generationName
                    catId = findIdByName(wdb, "categories", catName)
                    if (catId == -1L) catId = wdb.insert("categories", null, ContentValues().apply { put("name", catName) })
                    sciId = wdb.insert("scientific_names", null, ContentValues().apply {
                        put("category_id", catId)
                        put("name", sciName)
                        put("family", profile.familyName)
                        put("drug_group", profile.groupName)
                        put("generation", genName)
                        put("classification", profile.classificationText)
                        put("brands_summary", brandName)
                    })
                } else {
                    val c = wdb.rawQuery(
                        "SELECT s.category_id, c.name, COALESCE(NULLIF(s.generation,''),'عام / غير محدد') FROM scientific_names s JOIN categories c ON s.category_id=c.id WHERE s.id=?",
                        arrayOf(sciId.toString())
                    )
                    catId = -1L
                    if (c.moveToFirst()) {
                        catId = c.getLong(0); catName = c.getString(1); genName = c.getString(2)
                    }
                    c.close()
                    if (catId == -1L) {
                        catId = findIdByName(wdb, "categories", catName)
                        if (catId == -1L) catId = wdb.insert("categories", null, ContentValues().apply { put("name", catName) })
                    }
                }

                ensureBrandRecord(wdb, sciId, brandName, strength = strength, imagePath = file.absolutePath)
                syncBrandsSummary(wdb, sciId, brandName)
                openScientificDetail(catId, catName, genName, sciId, sciName)
                toast("تم حفظ البديل تحت: $sciName ← $brandName")
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    // ==================== OCR ذكي لاستخراج الاسم العلمي الصحيح ====================
    private fun extractDrugNameFromOcrText(fullText: String): String {
        val lowerFull = fullText.lowercase(Locale.US)
        for ((arKey, enVal) in arabicToGenericMap) {
            if (fullText.contains(arKey) || lowerFull.contains(enVal.lowercase(Locale.US))) {
                return enVal
            }
        }
        val lines = fullText.split(Regex("[\\r\\n]+")).map { it.trim() }.filter { it.isNotBlank() }
        // أولاً ابحث عن سطر عربي يبدو كاسم علمي (ينتهي بمقاطع دوائية شائعة)
        val arSuffixes = listOf("ين", "ول", "ام", "يد", "يل", "ازول", "سين", "ميب")
        for (line in lines) {
            for (token in line.split(Regex("[\\s,;/()-]+"))) {
                val cleanAr = token.replace(Regex("[^\\u0600-\\u06FF]"), "")
                val norm = normalizeArabic(cleanAr)
                arabicToGenericMap[norm]?.let { return it }
                if (cleanAr.length >= 6 && arSuffixes.any { cleanAr.endsWith(it) }) {
                    return cleanAr
                }
            }
        }
        // ثانياً ابحث عن اسم إنجليزي دوائي نظيف واستبعد الكلمات العامة
        val enSuffixes = listOf("mycin", "cillin", "floxacin", "statin", "sartan", "pril", "dipine", "prazole", "pam", "dine", "formin", "vir", "mab", "nib")
        val tokens = fullText.split(Regex("[\\r\\n\\s,;/()-]+"))
            .map { it.trim().replace(Regex("[^A-Za-z]"), "") }
            .filter { t ->
                val low = t.lowercase(Locale.US)
                t.length >= 5 && low !in ocrStopWords && !low.endsWith("mg") && !low.endsWith("ml")
            }
        tokens.firstOrNull { t -> enSuffixes.any { t.lowercase(Locale.US).endsWith(it) } }?.let { return it }
        return tokens.firstOrNull { it.length >= 6 } ?: ""
    }

    private fun recognizeTextFromImageOnline(file: File, onResult: (String) -> Unit) {
        toast("🌐 جارٍ استخراج الاسم العلمي من الصورة...")
        Thread {
            var extracted = ""
            try {
                val boundary = "----MedBoundary${System.currentTimeMillis()}"
                val conn = (URL("https://api.ocr.space/parse/image").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"; doOutput = true; connectTimeout = 25000; readTimeout = 25000
                    setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
                }
                DataOutputStream(conn.outputStream).use { out ->
                    out.writeBytes("--$boundary\r\nContent-Disposition: form-data; name=\"apikey\"\r\n\r\nhelloworld\r\n")
                    out.writeBytes("--$boundary\r\nContent-Disposition: form-data; name=\"language\"\r\n\r\nara\r\n")
                    out.writeBytes("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"drug.jpg\"\r\nContent-Type: image/jpeg\r\n\r\n")
                    out.write(file.readBytes())
                    out.writeBytes("\r\n--$boundary--\r\n")
                }
                if (conn.responseCode == 200) {
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    val parsed = JSONObject(body).optJSONArray("ParsedResults")
                    val fullText = parsed?.optJSONObject(0)?.optString("ParsedText", "") ?: ""
                    extracted = extractDrugNameFromOcrText(fullText)
                }
                conn.disconnect()
            } catch (_: Exception) {}
            runOnUiThread { onResult(extracted) }
        }.start()
    }

    private fun showRecognizedNameDialog(detectedName: String) {
        val input = EditText(this).apply {
            setText(detectedName)
            hint = "اكتب أو عدّل الاسم العلمي المستخرج"
        }
        AlertDialog.Builder(this)
            .setTitle("الاسم العلمي من الصورة")
            .setView(input)
            .setPositiveButton("جلب كامل البيانات") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isNotEmpty()) {
                    sciNameInput.setText(name)
                    fetchAndClassify(name)
                }
            }
            .setNegativeButton("إبقاء", null)
            .show()
    }

    private fun containsArabic(s: String): Boolean = s.any { it in '\u0600'..'\u06FF' }

    private fun normalizeArabic(s: String): String =
        s.replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا')
            .replace('ى', 'ي').replace('ة', 'ه').trim()

    private fun resolveGenericQuery(rawName: String, onResolved: (List<String>) -> Unit) {
        val cleaned = rawName.trim()
        val norm = normalizeArabic(cleaned)
        arabicToGenericMap[cleaned]?.let { onResolved(listOf(it)); return }
        arabicToGenericMap[norm]?.let { onResolved(listOf(it)); return }
        if (!containsArabic(cleaned)) {
            onResolved(listOf(cleaned))
            return
        }
        Thread {
            val candidates = LinkedHashSet<String>()
            translatePair(cleaned, "ar|en")?.let { t ->
                val cleanEn = t.replace(Regex("[^A-Za-z\\s-]"), "").trim()
                if (cleanEn.isNotBlank()) candidates.add(cleanEn)
            }
            translateFallback(cleaned)?.let { t ->
                val cleanEn = t.replace(Regex("[^A-Za-z\\s-]"), "").trim()
                if (cleanEn.isNotBlank()) candidates.add(cleanEn)
            }
            if (candidates.isEmpty()) candidates.add(cleaned)
            runOnUiThread { onResolved(candidates.toList()) }
        }.start()
    }

    private fun matchTreeProfile(queryName: String, item: JSONObject?): DrugTreeProfile {
        val lower = queryName.lowercase(Locale.US)
        treeProfiles.entries.firstOrNull { (k, _) -> lower.contains(k) }?.let { return it.value }
        val epc = item?.optJSONObject("openfda")?.optJSONArray("pharm_class_epc")
            ?.optString(0, "")?.replace(Regex("\\s*\\[[^]]*\\]"), "")?.trim() ?: ""
        val gen = if (epc.isNotBlank()) cleanText(translatePair(epc, "en|ar") ?: epc) else "عام / غير محدد"
        val cat = when {
            lower.contains("cillin") || lower.contains("cef") || lower.contains("mycin") || lower.contains("floxacin") -> "مضادات البكتيريا"
            lower.contains("formin") || lower.contains("gliptin") || lower.contains("buride") || lower.contains("piride") -> "أدوية السكري والأيض"
            lower.contains("statin") || lower.contains("sartan") || lower.contains("pril") || lower.contains("dipine") -> "القلب والأوعية"
            else -> "أصناف متنوعة"
        }
        return DrugTreeProfile(cat, cat, gen, gen, if (epc.isNotBlank()) "$cat ← $gen" else cat, "", "", "", "")
    }

    private fun queryOpenFdaItem(queryName: String): JSONObject? {
        val clean = queryName.trim()
        val encoded = URLEncoder.encode("\"$clean\"", "UTF-8")
        val simpleEncoded = URLEncoder.encode(clean, "UTF-8")
        val endpoints = listOf(
            "https://api.fda.gov/drug/label.json?search=(openfda.generic_name:$encoded+OR+openfda.substance_name:$encoded)&limit=1",
            "https://api.fda.gov/drug/label.json?search=openfda.brand_name:$encoded&limit=1",
            "https://api.fda.gov/drug/label.json?search=$simpleEncoded&limit=1"
        )
        for (urlStr in endpoints) {
            try {
                val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"; connectTimeout = 15000; readTimeout = 15000
                }
                val code = conn.responseCode
                if (code == 200) {
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    conn.disconnect()
                    val results = JSONObject(body).optJSONArray("results")
                    if (results != null && results.length() > 0) return results.getJSONObject(0)
                } else {
                    conn.disconnect()
                }
            } catch (_: Exception) {}
        }
        return null
    }

    private fun fetchAndClassify(sciName: String) {
        fetchBtn.isEnabled = false
        val old = fetchBtn.text
        fetchBtn.text = "⏳ جارٍ الجلب والفرز..."

        resolveGenericQuery(sciName) { candidates ->
            Thread {
                var matchedQuery = candidates.firstOrNull() ?: sciName
                var item: JSONObject? = null
                for (cand in candidates) {
                    val found = queryOpenFdaItem(cand)
                    if (found != null) {
                        item = found
                        matchedQuery = cand
                        break
                    }
                }

                val profile = matchTreeProfile(matchedQuery, item)
                var desc = ""; var ind = ""; var mech = ""; var contra = ""; var inter = ""
                var hasFallback = profile.descriptionHint.isNotBlank() || profile.mechanismHint.isNotBlank()

                if (item != null) {
                    val rawDesc = extractFdaField(item, "description")
                    val rawInd = extractFdaField(item, "indications_and_usage")
                    val rawMech = extractFdaField(item, "mechanism_of_action")
                    val rawContra = extractFdaField(item, "contraindications")
                    val rawInter = extractFdaField(item, "drug_interactions")
                    if (rawDesc.isNotBlank()) desc = cleanText(translatePair(rawDesc, "en|ar") ?: rawDesc)
                    if (rawInd.isNotBlank()) ind = cleanText(translatePair(rawInd, "en|ar") ?: rawInd)
                    mech = if (rawMech.isNotBlank()) cleanText(translatePair(rawMech, "en|ar") ?: rawMech) else profile.mechanismHint
                    contra = if (rawContra.isNotBlank()) cleanText(translatePair(rawContra, "en|ar") ?: rawContra) else profile.contraindicationsHint
                    inter = if (rawInter.isNotBlank()) cleanText(translatePair(rawInter, "en|ar") ?: rawInter) else profile.interactionsHint
                    hasFallback = true
                }

                runOnUiThread {
                    fetchBtn.isEnabled = true
                    fetchBtn.text = old
                    familyInput.setText(profile.familyName)
                    groupInput.setText(profile.groupName)
                    genInput.setText(profile.generationName)
                    classInput.setText(profile.classificationText)
                    if (desc.isNotBlank() || profile.descriptionHint.isNotBlank()) {
                        descInput.setText(desc.ifBlank { profile.descriptionHint })
                    }
                    if (ind.isNotBlank()) indInput.setText(ind)
                    if (mech.isNotBlank() || profile.mechanismHint.isNotBlank()) {
                        mechInput.setText(mech.ifBlank { profile.mechanismHint })
                    }
                    if (contra.isNotBlank() || profile.contraindicationsHint.isNotBlank()) {
                        contraInput.setText(contra.ifBlank { profile.contraindicationsHint })
                    }
                    if (inter.isNotBlank() || profile.interactionsHint.isNotBlank()) {
                        interInput.setText(inter.ifBlank { profile.interactionsHint })
                    }
                    if (hasFallback) {
                        toast("تم الجلب ($matchedQuery): ${profile.categoryName}")
                    } else {
                        toast("تم تعبئة التصنيف الأولي لـ ($sciName) — أكمل الوصف يدوياً")
                    }
                }
            }.start()
        }
    }

    private fun extractFdaField(item: JSONObject, key: String): String {
        val arr = item.optJSONArray(key) ?: return ""
        var t = arr.optString(0, "")
            .replace(Regex("(?i)^\\s*\\d+\\s*[A-Z\\s]+\\s*"), "")
            .replace("\\s+".toRegex(), " ").trim()
        if (t.length > 460) t = t.take(460) + "..."
        return t
    }

    private fun cleanText(raw: String): String =
        raw.replace(Regex("[^\\p{L}\\p{N}\\s.,،؛:()\\-/%←]"), " ")
            .replace(Regex("\\s+"), " ").trim()

    private fun translatePair(text: String, pair: String): String? = try {
        val q = URLEncoder.encode(text.take(420), "UTF-8")
        val conn = (URL("https://api.mymemory.translated.net/get?q=$q&langpair=$pair").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"; connectTimeout = 12000; readTimeout = 12000
        }
        if (conn.responseCode == 200) {
            val res = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                .optJSONObject("responseData")?.optString("translatedText", "")?.trim()?.takeIf { it.isNotBlank() }
            conn.disconnect(); res
        } else { conn.disconnect(); null }
    } catch (_: Exception) { null }

    private fun translateFallback(arabicText: String): String? = try {
        val q = URLEncoder.encode(arabicText, "UTF-8")
        val conn = (URL("https://lingva.ml/api/v1/ar/en/$q").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"; connectTimeout = 10000; readTimeout = 10000
        }
        if (conn.responseCode == 200) {
            val res = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                .optString("translation", "").trim().takeIf { it.isNotBlank() }
            conn.disconnect(); res
        } else { conn.disconnect(); null }
    } catch (_: Exception) { null }

    private fun saveEntryAndOpenSortedView() {
        val name = sciNameInput.text.toString().trim()
        if (name.isEmpty()) { toast("الرجاء كتابة الاسم العلمي"); return }
        val profile = matchTreeProfile(name, null)
        val catName = familyInput.text.toString().trim().ifBlank { profile.categoryName }
        val groupName = groupInput.text.toString().trim().ifBlank { profile.groupName }
        val genName = genInput.text.toString().trim().ifBlank { profile.generationName }
        val classText = classInput.text.toString().trim().ifBlank { "$catName ← $groupName ← $genName" }
        val rawBrands = brandsInput.text.toString().trim()

        val wdb = db.writableDatabase
        var catId = findIdByName(wdb, "categories", catName)
        if (catId == -1L) catId = wdb.insert("categories", null, ContentValues().apply { put("name", catName) })

        val existingId = findIdByName(wdb, "scientific_names", name)
        val existingRow = if (existingId != -1L) getScientificRow(wdb, existingId) else null

        val cv = ContentValues().apply {
            put("category_id", catId)
            put("name", name)
            put("family", catName)
            put("drug_group", groupName)
            put("generation", genName)
            put("classification", classText)
            put("brands_summary", existingRow?.brandsSummary ?: rawBrands)
            put("description", descInput.text.toString().trim().ifBlank { existingRow?.description ?: "" })
            put("indications", indInput.text.toString().trim().ifBlank { existingRow?.indications ?: "" })
            put("mechanism", mechInput.text.toString().trim().ifBlank { existingRow?.mechanism ?: "" })
            put("contraindications", contraInput.text.toString().trim().ifBlank { existingRow?.contraindications ?: "" })
            put("interactions", interInput.text.toString().trim().ifBlank { existingRow?.interactions ?: "" })
            put("image_path", currentEntryImgPath ?: existingRow?.imagePath)
        }
        val sciId = if (existingId == -1L) wdb.insert("scientific_names", null, cv)
        else { wdb.update("scientific_names", cv, "id=?", arrayOf(existingId.toString())); existingId }

        splitBrandNames(rawBrands).forEach { brand ->
            ensureBrandRecord(wdb, sciId, brand)
        }
        syncBrandsSummary(wdb, sciId, rawBrands)

        for (et in listOf(
            sciNameInput, familyInput, groupInput, genInput, classInput,
            brandsInput, descInput, indInput, mechInput, contraInput, interInput
        )) et.setText("")
        currentEntryImgPath = null; sciPreview.setImageDrawable(null)

        openScientificDetail(catId, catName, genName, sciId, name)
        toast("تم الحفظ والفرز تحت: $catName ← $genName")
    }

    private fun openScientificDetail(catId: Long, catName: String, genName: String, sciId: Long, name: String) {
        val row = getScientificRow(db.readableDatabase, sciId)
        selectedCatId = catId; selectedCatName = catName; selectedGenName = genName; selectedSciId = sciId; selectedSciName = name
        selectedSciFamily = row.family; selectedSciGroup = row.drugGroup; selectedSciGen = row.generation; selectedSciClass = row.classification
        selectedSciBrandsSum = row.brandsSummary; selectedSciDesc = row.description; selectedSciInd = row.indications
        selectedSciMech = row.mechanism; selectedSciContra = row.contraindications; selectedSciInter = row.interactions; selectedSciImg = row.imagePath
        currentLevel = 4; refreshView()
    }

    // ==================== صفحات الشجرة ====================
    private fun loadCategories() {
        val c = db.readableDatabase.rawQuery("SELECT c.id, c.name, COUNT(s.id) FROM categories c LEFT JOIN scientific_names s ON c.id = s.category_id GROUP BY c.id ORDER BY c.name", null)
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
        val c = db.readableDatabase.rawQuery("SELECT COALESCE(NULLIF(generation, ''), 'عام / غير محدد'), COUNT(*) FROM scientific_names WHERE category_id=? GROUP BY 1 ORDER BY 1", arrayOf(catId.toString()))
        while (c.moveToNext()) {
            val gen = c.getString(0); val cnt = c.getInt(1)
            mainContainer.addView(makeCard(gen, "عدد الأصناف: $cnt", null) { selectedGenName = gen; currentLevel = 3; refreshView() })
        }
        c.close()
    }

    private fun loadScientificByGeneration(catId: Long, genName: String) {
        val c = db.readableDatabase.rawQuery("SELECT id, name, brands_summary, image_path FROM scientific_names WHERE category_id=? AND COALESCE(NULLIF(generation, ''), 'عام / غير محدد')=? ORDER BY name", arrayOf(catId.toString(), genName))
        while (c.moveToNext()) {
            val id = c.getLong(0); val name = c.getString(1); val sum = c.getString(2) ?: ""; val img = c.getString(3)
            val card = makeCard(name, if (sum.isNotBlank()) "تجاري: $sum" else genName, img) { openScientificDetail(catId, selectedCatName, genName, id, name) }
            if (editMode) addDeleteButton(card) { confirmDelete("حذف ($name)؟") { db.writableDatabase.delete("scientific_names", "id=?", arrayOf(id.toString())); refreshView() } }
            mainContainer.addView(card)
        }
        c.close()
    }

    private fun addScientificInfoBanner() {
        val banner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = roundBg(cardColor, 20f); setPadding(24, 20, 24, 20)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 14 }
        }
        val topRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, 0, 0, 12) }
        val imgView = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(170, 170).apply { marginEnd = 14 }; scaleType = ImageView.ScaleType.CENTER_CROP; background = roundBg(imgBgColor, 14f)
            val p = selectedSciImg
            if (p != null && File(p).exists()) setImageBitmap(BitmapFactory.decodeFile(p))
            setOnClickListener { if (p != null && File(p).exists()) showImageEditorDialog(selectedSciName, p) { refreshView() } }
        }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) }
        col.addView(TextView(this).apply { text = "🌳 العائلة: $selectedCatName • المجموعة: $selectedSciGroup • الجيل: $selectedSciGen"; textSize = detailFontSizeSp; typeface = Typeface.DEFAULT_BOLD; setTextColor(textPrimary) })
        col.addView(TextView(this).apply { text = "💊 تجاري: ${selectedSciBrandsSum.ifBlank { "غير مسجل" }}"; textSize = detailFontSizeSp; setTextColor(accentColor) })
        topRow.addView(imgView); topRow.addView(col); banner.addView(topRow)

        for ((label, valText, colHex) in listOf(
            Triple("📝 الوصف", selectedSciDesc, textPrimary),
            Triple("⚙️ آلية العمل", selectedSciMech, accentColor),
            Triple("📋 دواعي الاستخدام", selectedSciInd, textPrimary),
            Triple("⛔ موانع الاستخدام", selectedSciContra, dangerColor),
            Triple("⚠️ التداخلات الدوائية", selectedSciInter, textSecondary)
        )) {
            banner.addView(TextView(this).apply {
                text = "$label: ${valText.ifBlank { "غير محدد" }}"
                textSize = detailFontSizeSp
                setLineSpacing(6f, 1.25f)
                setTextColor(colHex)
                setPadding(0, 4, 0, 8)
            })
        }

        val fontRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = 8 }
        }
        fontRow.addView(Button(this).apply {
            text = "🔎 تكبير الخط"
            textSize = 12f; setTextColor(Color.WHITE); background = roundBg(Color.parseColor("#37474F"), 14f)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = 8 }
            setOnClickListener {
                detailFontSizeSp = if (detailFontSizeSp >= 20f) 14f else detailFontSizeSp + 2f
                getSharedPreferences("med_prefs", Context.MODE_PRIVATE).edit().putFloat("detail_font_sp", detailFontSizeSp).apply()
                refreshView()
            }
        })
        fontRow.addView(Button(this).apply {
            text = "📖 وضع قراءة"
            textSize = 12f; setTextColor(Color.WHITE); background = roundBg(Color.parseColor("#00695C"), 14f)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { showReaderDialog() }
        })
        banner.addView(fontRow)

        banner.addView(Button(this).apply {
            text = "✏️ تعديل الصنف"; textSize = 12f; setTextColor(Color.WHITE); background = roundBg(Color.parseColor("#455A64"), 14f)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = 10 }
            setOnClickListener { editCurrentScientificInEntryPanel() }
        })
        banner.addView(Button(this).apply {
            text = "+ إضافة بديل تجاري بصورة"; textSize = 12f; setTextColor(Color.WHITE); background = roundBg(accentColor, 14f)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = 8 }
            setOnClickListener { showAddBrandDialog() }
        })
        mainContainer.addView(banner)
    }

    private fun showReaderDialog() {
        val sv = ScrollView(this).apply { setBackgroundColor(bgColor); setPadding(28, 24, 28, 28) }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val content = """
            🌳 العائلة: $selectedCatName
            🧩 المجموعة: $selectedSciGroup
            🧬 الجيل: $selectedSciGen
            💊 تجاري: ${selectedSciBrandsSum.ifBlank { "غير مسجل" }}

            📝 الوصف:
            ${selectedSciDesc.ifBlank { "غير محدد" }}

            ⚙️ آلية العمل:
            ${selectedSciMech.ifBlank { "غير محدد" }}

            📋 دواعي الاستخدام:
            ${selectedSciInd.ifBlank { "غير محدد" }}

            ⛔ موانع الاستخدام:
            ${selectedSciContra.ifBlank { "غير محدد" }}

            ⚠️ التداخلات الدوائية:
            ${selectedSciInter.ifBlank { "غير محدد" }}
        """.trimIndent()
        box.addView(TextView(this).apply {
            text = content
            textSize = 19f
            setLineSpacing(10f, 1.35f)
            setTextColor(textPrimary)
        })
        sv.addView(box)
        AlertDialog.Builder(this)
            .setTitle(selectedSciName)
            .setView(sv)
            .setPositiveButton("إغلاق", null)
            .show()
    }

    private fun loadBrands(sciId: Long) {
        val c = db.readableDatabase.rawQuery("SELECT id, name, strength, form, notes, image_path FROM brands WHERE sci_id=? ORDER BY name", arrayOf(sciId.toString()))
        while (c.moveToNext()) {
            val id = c.getLong(0); val name = c.getString(1); val str = c.getString(2) ?: ""; val form = c.getString(3) ?: ""; val notes = c.getString(4) ?: ""; val img = c.getString(5)
            val card = makeCard(name, "$str $form • $notes".trim(), img) { if (img != null && File(img).exists()) showImageEditorDialog(name, img) { refreshView() } }
            if (editMode) addDeleteButton(card) {
                confirmDelete("حذف ($name)؟") {
                    val wdb = db.writableDatabase
                    wdb.delete("brands", "id=?", arrayOf(id.toString()))
                    syncBrandsSummary(wdb, sciId)
                    openScientificDetail(selectedCatId, selectedCatName, selectedGenName, sciId, selectedSciName)
                }
            }
            mainContainer.addView(card)
        }
        c.close()
    }

    private fun showSearchResults(query: String) {
        entryPanel.visibility = View.GONE; backBtn.visibility = View.VISIBLE; headerTitle.text = "نتائج البحث"; mainContainer.removeAllViews()
        val like = "%$query%"
        val c = db.readableDatabase.rawQuery("""
            SELECT s.id, s.name, s.generation, s.brands_summary, s.image_path, c.id, c.name
            FROM scientific_names s JOIN categories c ON s.category_id = c.id
            WHERE s.name LIKE ? OR s.brands_summary LIKE ? OR s.family LIKE ? OR s.drug_group LIKE ? OR s.generation LIKE ? OR s.description LIKE ? OR s.indications LIKE ? OR s.interactions LIKE ? OR c.name LIKE ?
            ORDER BY c.name, s.generation, s.name
        """, arrayOf(like, like, like, like, like, like, like, like, like))
        if (c.count == 0) addEmptyHint("لا توجد نتائج لـ \"$query\"")
        while (c.moveToNext()) {
            val id = c.getLong(0); val name = c.getString(1); val gen = c.getString(2) ?: ""; val sum = c.getString(3) ?: ""; val img = c.getString(4); val catId = c.getLong(5); val catName = c.getString(6)
            mainContainer.addView(makeCard(name, "$catName ← $gen" + if (sum.isNotBlank()) " • $sum" else "", img) {
                searchBar.setText(""); openScientificDetail(catId, catName, gen, id, name)
            })
        }
        c.close()
    }

    private fun showAddBrandDialog() {
        imageTargetIsScientific = false; tempBrandImgPath = null
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(28, 18, 28, 12) }
        val nameEt = EditText(this).apply { hint = "الاسم التجاري" }; val strEt = EditText(this).apply { hint = "التركيز" }; val formEt = EditText(this).apply { hint = "الشكل الدوائي" }
        val imgView = ImageView(this).apply { layoutParams = LinearLayout.LayoutParams(220, 180).apply { gravity = Gravity.CENTER }; setBackgroundColor(imgBgColor) }
        tempBrandImgView = imgView
        box.addView(nameEt); box.addView(strEt); box.addView(formEt)
        box.addView(Button(this).apply { text = "🖼️ اختيار صورة"; setOnClickListener { startActivityForResult(Intent(Intent.ACTION_PICK, MediaStore.Images.Media.EXTERNAL_CONTENT_URI), REQ_PICK_IMAGE) } })
        box.addView(imgView)
        AlertDialog.Builder(this).setTitle("إضافة بديل تجاري").setView(box)
            .setPositiveButton("حفظ") { _, _ ->
                val bName = nameEt.text.toString().trim()
                if (bName.isEmpty()) return@setPositiveButton
                val wdb = db.writableDatabase
                ensureBrandRecord(
                    wdb,
                    selectedSciId,
                    bName,
                    strength = strEt.text.toString().trim(),
                    form = formEt.text.toString().trim(),
                    imagePath = tempBrandImgPath
                )
                syncBrandsSummary(wdb, selectedSciId, bName)
                openScientificDetail(selectedCatId, selectedCatName, selectedGenName, selectedSciId, selectedSciName)
            }.setNegativeButton("إلغاء", null).show()
    }

    private fun showImageEditorDialog(title: String, path: String, onSaved: () -> Unit) {
        var bmp = BitmapFactory.decodeFile(path) ?: return
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16, 12, 16, 8)
        }
        val iv = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 980)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setBackgroundColor(Color.BLACK)
            setImageBitmap(bmp)
            setOnClickListener { showFullscreenImageDialog(title, bmp) }
        }
        val hintTv = TextView(this).apply {
            text = "اضغط على الصورة لفتحها بملء الشاشة"
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(textSecondary)
            setPadding(0, 6, 0, 6)
        }
        val row1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        row1.addView(Button(this).apply { text = "⛶ ملء"; setOnClickListener { showFullscreenImageDialog(title, bmp) } })
        row1.addView(Button(this).apply { text = "✂️ قص"; setOnClickListener { showCropDialog(title, bmp) { cropped -> bmp = cropped; iv.setImageBitmap(bmp) } } })
        row1.addView(Button(this).apply { text = "↻ 90°"; setOnClickListener { bmp = transform(bmp, 90f); iv.setImageBitmap(bmp) } })
        row1.addView(Button(this).apply { text = "⇄ قلب"; setOnClickListener { bmp = transform(bmp, 0f, true); iv.setImageBitmap(bmp) } })

        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        row2.addView(Button(this).apply { text = "🔍 استخراج الاسم العلمي"; setOnClickListener { recognizeTextFromImageOnline(File(path)) { showRecognizedNameDialog(it) } } })
        row2.addView(Button(this).apply {
            text = "📤"
            setOnClickListener {
                val uri = FileProvider.getUriForFile(this@MainActivity, "$packageName.fileprovider", File(path))
                startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                    type = "image/jpeg"; putExtra(Intent.EXTRA_STREAM, uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }, "مشاركة"))
            }
        })
        box.addView(iv); box.addView(hintTv); box.addView(row1); box.addView(row2)
        val dialog = AlertDialog.Builder(this).setTitle(title).setView(box)
            .setPositiveButton("حفظ") { _, _ ->
                val targetFile = saveOrganizedImage(bmp, title)
                if (path != targetFile.absolutePath) {
                    if (currentEntryImgPath == path) currentEntryImgPath = targetFile.absolutePath
                    if (selectedSciImg == path) {
                        selectedSciImg = targetFile.absolutePath
                        db.writableDatabase.update("scientific_names", ContentValues().apply { put("image_path", targetFile.absolutePath) }, "id=?", arrayOf(selectedSciId.toString()))
                    }
                    db.writableDatabase.update("brands", ContentValues().apply { put("image_path", targetFile.absolutePath) }, "image_path=?", arrayOf(path))
                }
                onSaved()
            }
            .setNegativeButton("إغلاق", null).create()
        dialog.show()
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.96).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    private fun saveOrganizedImage(bmp: Bitmap, label: String): File {
        val dir = File(filesDir, "catalog_images").apply { if (!exists()) mkdirs() }
        val safeLabel = label.replace(Regex("[^\\p{L}\\p{N}_-]"), "_").take(24)
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val outFile = File(dir, "${safeLabel}_$stamp.jpg")
        FileOutputStream(outFile).use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        return outFile
    }

    private fun showCropDialog(title: String, src: Bitmap, onCropped: (Bitmap) -> Unit) {
        val cropView = object : View(this) {
            var rect = RectF(width * 0.1f, height * 0.2f, width * 0.9f, height * 0.8f)
            private var activeCorner = -1
            private val paintBox = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#2A9D8F"); style = Paint.Style.STROKE; strokeWidth = 5f
            }
            private val paintHandle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE; style = Paint.Style.FILL
            }
            private val paintDim = Paint().apply { color = Color.parseColor("#88000000") }

            override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
                super.onSizeChanged(w, h, oldw, oldh)
                rect = RectF(w * 0.1f, h * 0.22f, w * 0.9f, h * 0.78f)
            }

            override fun onDraw(canvas: Canvas) {
                super.onDraw(canvas)
                val scale = minOf(width.toFloat() / src.width, height.toFloat() / src.height)
                val dw = src.width * scale; val dh = src.height * scale
                val dx = (width - dw) / 2f; val dy = (height - dh) / 2f
                canvas.drawBitmap(src, null, RectF(dx, dy, dx + dw, dy + dh), null)
                canvas.drawRect(0f, 0f, width.toFloat(), rect.top, paintDim)
                canvas.drawRect(0f, rect.bottom, width.toFloat(), height.toFloat(), paintDim)
                canvas.drawRect(0f, rect.top, rect.left, rect.bottom, paintDim)
                canvas.drawRect(rect.right, rect.top, width.toFloat(), rect.bottom, paintDim)
                canvas.drawRect(rect, paintBox)
                for ((cx, cy) in listOf(rect.left to rect.top, rect.right to rect.top, rect.left to rect.bottom, rect.right to rect.bottom)) {
                    canvas.drawCircle(cx, cy, 16f, paintHandle)
                }
            }

            override fun onTouchEvent(event: MotionEvent): Boolean {
                val x = event.x.coerceIn(0f, width.toFloat()); val y = event.y.coerceIn(0f, height.toFloat())
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        val pts = listOf(rect.left to rect.top, rect.right to rect.top, rect.left to rect.bottom, rect.right to rect.bottom)
                        activeCorner = pts.indexOfFirst { (px, py) -> kotlin.math.hypot(x - px, y - py) < 65f }
                    }
                    MotionEvent.ACTION_MOVE -> {
                        when (activeCorner) {
                            0 -> { rect.left = x.coerceAtMost(rect.right - 120f); rect.top = y.coerceAtMost(rect.bottom - 120f) }
                            1 -> { rect.right = x.coerceAtLeast(rect.left + 120f); rect.top = y.coerceAtMost(rect.bottom - 120f) }
                            2 -> { rect.left = x.coerceAtMost(rect.right - 120f); rect.bottom = y.coerceAtLeast(rect.top + 120f) }
                            3 -> { rect.right = x.coerceAtLeast(rect.left + 120f); rect.bottom = y.coerceAtLeast(rect.top + 120f) }
                            else -> {
                                val dx = x - rect.centerX(); val dy = y - rect.centerY()
                                rect.offset(dx * 0.25f, dy * 0.25f)
                            }
                        }
                        invalidate()
                    }
                    MotionEvent.ACTION_UP -> activeCorner = -1
                }
                return true
            }

            fun buildCroppedBitmap(): Bitmap {
                val scale = minOf(width.toFloat() / src.width, height.toFloat() / src.height)
                val dw = src.width * scale; val dh = src.height * scale
                val dx = (width - dw) / 2f; val dy = (height - dh) / 2f
                val left = ((rect.left - dx) / scale).toInt().coerceIn(0, src.width - 1)
                val top = ((rect.top - dy) / scale).toInt().coerceIn(0, src.height - 1)
                val right = ((rect.right - dx) / scale).toInt().coerceIn(left + 1, src.width)
                val bottom = ((rect.bottom - dy) / scale).toInt().coerceIn(top + 1, src.height)
                return Bitmap.createBitmap(src, left, top, right - left, bottom - top)
            }
        }.apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 920)
            setBackgroundColor(Color.BLACK)
        }

        AlertDialog.Builder(this)
            .setTitle("قص الصورة — $title")
            .setView(cropView)
            .setPositiveButton("تطبيق القص") { _, _ ->
                onCropped(cropView.buildCroppedBitmap())
                toast("تم قص الصورة")
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun showFullscreenImageDialog(title: String, bmp: Bitmap) {
        val container = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        val fullIv = ImageView(this).apply {
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setImageBitmap(bmp)
        }
        var zoomed = false
        fullIv.setOnClickListener {
            zoomed = !zoomed
            val scale = if (zoomed) 1.85f else 1f
            fullIv.animate().scaleX(scale).scaleY(scale).setDuration(180).start()
        }
        val closeBtn = Button(this).apply {
            text = "✕ إغلاق"
            setTextColor(Color.WHITE)
            background = roundBg(Color.parseColor("#88000000"), 14f)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.END
            ).apply { setMargins(24, 24, 24, 24) }
        }
        container.addView(fullIv); container.addView(closeBtn)
        val fullDialog = AlertDialog.Builder(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
            .setView(container).create()
        closeBtn.setOnClickListener { fullDialog.dismiss() }
        fullDialog.show()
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
                    val file = saveOrganizedImage(it, if (imageTargetIsScientific) "sci" else "brand")
                    if (imageTargetIsScientific) {
                        currentEntryImgPath = file.absolutePath; sciPreview.setImageBitmap(it)
                        recognizeTextFromImageOnline(file) { detected -> showRecognizedNameDialog(detected) }
                    } else { tempBrandImgPath = file.absolutePath; tempBrandImgView?.setImageBitmap(it) }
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
                    "SELECT name, family, drug_group, generation, classification, brands_summary, description, indications, mechanism, contraindications, interactions FROM scientific_names WHERE category_id=?",
                    arrayOf(c1.getLong(0).toString())
                )
                while (c2.moveToNext()) {
                    scis.put(JSONObject().put("name", c2.getString(0)).put("family", c2.getString(1) ?: "").put("drug_group", c2.getString(2) ?: "")
                        .put("generation", c2.getString(3) ?: "").put("classification", c2.getString(4) ?: "").put("brands_summary", c2.getString(5) ?: "")
                        .put("description", c2.getString(6) ?: "").put("indications", c2.getString(7) ?: "").put("mechanism", c2.getString(8) ?: "")
                        .put("contraindications", c2.getString(9) ?: "").put("interactions", c2.getString(10) ?: ""))
                }
                c2.close(); cats.put(catObj.put("scientific_names", scis))
            }
            c1.close()
            val file = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "med_backup_${SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())}.json")
            file.writeText(root.put("categories", cats).toString(2)); toast("تم الحفظ: ${file.name}")
        } catch (e: Exception) { toast("فشل التصدير: ${e.message}") }
    }

    private fun importCatalogFromUri(uri: Uri) {
        try {
            val cats = JSONObject(contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: return).optJSONArray("categories") ?: return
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
                            put("category_id", catId); put("name", sName); put("family", s.optString("family", catName))
                            put("drug_group", s.optString("drug_group", "")); put("generation", s.optString("generation", "عام / غير محدد"))
                            put("classification", s.optString("classification", "")); put("brands_summary", s.optString("brands_summary", ""))
                            put("description", s.optString("description", "")); put("indications", s.optString("indications", ""))
                            put("mechanism", s.optString("mechanism", "")); put("contraindications", s.optString("contraindications", ""))
                            put("interactions", s.optString("interactions", ""))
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
        db.rawQuery("SELECT family, drug_group, generation, classification, brands_summary, description, indications, mechanism, contraindications, interactions, image_path FROM scientific_names WHERE id=? LIMIT 1", arrayOf(id.toString())).use {
            if (it.moveToFirst()) SciInfoRow(it.getString(0) ?: "", it.getString(1) ?: "", it.getString(2) ?: "", it.getString(3) ?: "", it.getString(4) ?: "", it.getString(5) ?: "", it.getString(6) ?: "", it.getString(7) ?: "", it.getString(8) ?: "", it.getString(9) ?: "", it.getString(10))
            else SciInfoRow("", "", "", "", "", "", "", "", "", "", null)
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
