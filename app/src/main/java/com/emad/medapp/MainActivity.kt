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
class MedDbHelper(context: Context) : SQLiteOpenHelper(context, "med_catalog.db", null, 4) {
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
                classification TEXT DEFAULT '',
                brands_summary TEXT DEFAULT '',
                indications TEXT DEFAULT '',
                mechanism TEXT DEFAULT '',
                contraindications TEXT DEFAULT '',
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
    }

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
    }
}

private data class SciInfoRow(
    val classification: String,
    val brandsSummary: String,
    val indications: String,
    val mechanism: String,
    val contraindications: String,
    val imagePath: String?
)

// ==================== 2. الواجهة والمنطق الكامل ====================
class MainActivity : Activity() {

    private lateinit var db: MedDbHelper
    private lateinit var rootLayout: LinearLayout
    private lateinit var mainContainer: LinearLayout
    private lateinit var searchBar: EditText
    private lateinit var headerTitle: TextView
    private lateinit var backBtn: Button
    private lateinit var editToggleBtn: ToggleButton
    private lateinit var themeBtn: Button
    private lateinit var addBtn: Button
    private lateinit var backupBtn: Button

    private var currentLevel = 0 // 0=Categories, 1=Scientific, 2=Brands
    private var selectedCatId = -1L
    private var selectedCatName = ""
    private var selectedSciId = -1L
    private var selectedSciName = ""
    private var selectedSciClassification = ""
    private var selectedSciBrandsSummary = ""
    private var selectedSciIndications = ""
    private var selectedSciMechanism = ""
    private var selectedSciContraindications = ""
    private var selectedSciImagePath: String? = null
    private var editMode = false
    private var isDarkMode = true

    // للتعامل مع الصور والملفات
    private var tempImagePath: String? = null
    private var tempImageView: ImageView? = null
    private var imageTargetIsScientific = false
    private var activeSciDialogPreview: ImageView? = null
    private var activeSciDialogImagePath: String? = null

    private val REQ_PICK_IMAGE = 101
    private val REQ_CAMERA = 102
    private val REQ_IMPORT_JSON = 103

    // لوحة الألوان (تتبدل بين الليلي والنهاري)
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
        "سيفتریاكسون" to "Ceftriaxone",
        "سيفترياكسون" to "Ceftriaxone"
    )

    private val localClassMap = mapOf(
        "amoxicillin" to "مضاد حيوي — بيتا لاكتام / بنسلينات أمينية (الجيل المطوّر)",
        "ampicillin" to "مضاد حيوي — بيتا لاكتام / بنسلينات أمينية",
        "cephalexin" to "مضاد حيوي — سيفالوسبورينات (الجيل الأول)",
        "cefadroxil" to "مضاد حيوي — سيفالوسبورينات (الجيل الأول)",
        "cefuroxime" to "مضاد حيوي — سيفالوسبورينات (الجيل الثاني)",
        "cefixime" to "مضاد حيوي — سيفالوسبورينات (الجيل الثالث)",
        "ceftriaxone" to "مضاد حيوي — سيفالوسبورينات (الجيل الثالث)",
        "cefotaxime" to "مضاد حيوي — سيفالوسبورينات (الجيل الثالث)",
        "cefepime" to "مضاد حيوي — سيفالوسبورينات (الجيل الرابع)",
        "ceftaroline" to "مضاد حيوي — سيفالوسبورينات (الجيل الخامس)",
        "azithromycin" to "مضاد حيوي — ماكروليدات (الجيل الثاني / أزاليدات)",
        "erythromycin" to "مضاد حيوي — ماكروليدات (الجيل الأول)",
        "clarithromycin" to "مضاد حيوي — ماكروليدات (الجيل الثاني)",
        "ciprofloxacin" to "مضاد حيوي — فلوروكينولونات (الجيل الثاني)",
        "levofloxacin" to "مضاد حيوي — فلوروكينولونات (الجيل الثالث)",
        "moxifloxacin" to "مضاد حيوي — فلوروكينولونات (الجيل الرابع)",
        "metronidazole" to "مضاد حيوي ولاهوائيات — نيتروإيميدازول",
        "acetaminophen" to "مسكن وخافض حرارة — مشتقات بارا-أمينوفينول",
        "ibuprofen" to "مضاد التهاب غير ستيرويدي (NSAID) — حمض البروبيونيك",
        "diclofenac" to "مضاد التهاب غير ستيرويدي (NSAID) — مشتقات حمض الخليك",
        "omeprazole" to "مثبط مضخة البروتون (PPI) — علاج الحموضة والقرحة"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        db = MedDbHelper(this)

        val prefs = getSharedPreferences("med_prefs", Context.MODE_PRIVATE)
        isDarkMode = prefs.getBoolean("dark_mode", true)
        applyThemePalette()

        rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 32, 24, 24)
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, 14)
        }

        backBtn = Button(this).apply {
            text = "◀"
            textSize = 14f
            setPadding(18, 8, 18, 8)
            visibility = View.GONE
            setOnClickListener { goBack() }
        }

        headerTitle = TextView(this).apply {
            text = "دليل الأدوية والبدائل"
            textSize = 19f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        themeBtn = Button(this).apply {
            text = if (isDarkMode) "☀️" else "🌙"
            textSize = 14f
            setPadding(16, 8, 16, 8)
            setOnClickListener {
                isDarkMode = !isDarkMode
                prefs.edit().putBoolean("dark_mode", isDarkMode).apply()
                applyTheme()
            }
        }

        editToggleBtn = ToggleButton(this).apply {
            textOff = "🔒"
            textOn = "🔓"
            text = "🔒"
            textSize = 13f
            setPadding(14, 8, 14, 8)
            setOnCheckedChangeListener { _, isChecked ->
                editMode = isChecked
                refreshCurrentView()
            }
        }

        topBar.addView(backBtn)
        topBar.addView(headerTitle)
        topBar.addView(themeBtn)
        topBar.addView(editToggleBtn)
        rootLayout.addView(topBar)

        searchBar = EditText(this).apply {
            hint = "ابحث بالاسم التجاري أو العلمي أو التصنيف..."
            setPadding(28, 20, 28, 20)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 14 }
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) {
                    val q = s?.toString()?.trim() ?: ""
                    if (q.isNotEmpty()) showSearchResults(q)
                    else refreshCurrentView()
                }
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            })
        }
        rootLayout.addView(searchBar)

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }
        mainContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        scroll.addView(mainContainer)
        rootLayout.addView(scroll)

        val bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 14, 0, 0)
        }

        addBtn = Button(this).apply {
            text = "+ إضافة"
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = 12
            }
            setOnClickListener { handleAddAction() }
        }

        backupBtn = Button(this).apply {
            text = "💾 بيانات"
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { showDataMenuDialog() }
        }

        bottomBar.addView(addBtn)
        bottomBar.addView(backupBtn)
        rootLayout.addView(bottomBar)

        setContentView(rootLayout)
        applyTheme()
    }

    private fun showDataMenuDialog() {
        AlertDialog.Builder(this)
            .setTitle("النسخ الاحتياطي والاستيراد")
            .setItems(arrayOf("تصدير نسخة JSON إلى Downloads", "استيراد كتالوج JSON")) { _, which ->
                when (which) {
                    0 -> exportBackupToDownloads()
                    1 -> openJsonPicker()
                }
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun openJsonPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/json"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/json", "text/plain", "*/*"))
        }
        startActivityForResult(intent, REQ_IMPORT_JSON)
    }

    private fun applyThemePalette() {
        if (isDarkMode) {
            bgColor = Color.parseColor("#121212")
            cardColor = Color.parseColor("#1E1E1E")
            imgBgColor = Color.parseColor("#2B2B2B")
            textPrimary = Color.parseColor("#EAEAEA")
            textSecondary = Color.parseColor("#A0A0A0")
        } else {
            bgColor = Color.parseColor("#F4F6F8")
            cardColor = Color.parseColor("#FFFFFF")
            imgBgColor = Color.parseColor("#E5E9EE")
            textPrimary = Color.parseColor("#182026")
            textSecondary = Color.parseColor("#5C6B73")
        }
    }

    private fun applyTheme() {
        applyThemePalette()
        window.decorView.setBackgroundColor(bgColor)
        rootLayout.setBackgroundColor(bgColor)
        themeBtn.text = if (isDarkMode) "☀️" else "🌙"

        headerTitle.setTextColor(textPrimary)
        backBtn.setTextColor(textPrimary)
        backBtn.background = roundBg(cardColor, 16f)
        themeBtn.setTextColor(textPrimary)
        themeBtn.background = roundBg(cardColor, 16f)
        editToggleBtn.setTextColor(textPrimary)
        editToggleBtn.background = roundBg(cardColor, 16f)

        searchBar.setTextColor(textPrimary)
        searchBar.setHintTextColor(textSecondary)
        searchBar.background = roundBg(cardColor, 18f)

        addBtn.background = roundBg(accentColor, 18f)
        backupBtn.setTextColor(textPrimary)
        backupBtn.background = roundBg(cardColor, 18f)

        refreshCurrentView()
    }

    private fun refreshCurrentView() {
        mainContainer.removeAllViews()
        when (currentLevel) {
            0 -> {
                backBtn.visibility = View.GONE
                headerTitle.text = "العائلات العلاجية"
                loadCategories()
            }
            1 -> {
                backBtn.visibility = View.VISIBLE
                headerTitle.text = selectedCatName
                loadScientificNames(selectedCatId)
            }
            2 -> {
                backBtn.visibility = View.VISIBLE
                headerTitle.text = "$selectedSciName (البدائل)"
                addScientificInfoBanner()
                loadBrands(selectedSciId)
            }
        }
    }

    private fun goBack() {
        searchBar.setText("")
        if (currentLevel > 0) {
            currentLevel--
            refreshCurrentView()
        }
    }

    override fun onBackPressed() {
        if (currentLevel > 0) goBack()
        else super.onBackPressed()
    }

    private fun addScientificInfoBanner() {
        val banner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundBg(cardColor, 20f)
            setPadding(24, 20, 24, 20)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 16 }
        }

        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, 10)
        }

        val sciImg = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(190, 190).apply { marginEnd = 16 }
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = roundBg(imgBgColor, 14f)
            val p = selectedSciImagePath
            if (p != null && File(p).exists()) setImageBitmap(BitmapFactory.decodeFile(p))
            setOnClickListener {
                val cur = selectedSciImagePath
                if (cur != null && File(cur).exists()) {
                    showImageEditorDialog(selectedSciName, selectedSciName, cur, persistChanges = true) {
                        refreshCurrentView()
                    }
                } else {
                    toast("اضغط (تعديل / صورة الصنف) لإضافة صورة")
                }
            }
        }

        val infoCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        val cls = selectedSciClassification.ifBlank { "غير محدد" }
        val brandsSum = selectedSciBrandsSummary.ifBlank { "غير مسجلة" }
        val ind = selectedSciIndications.ifBlank { "غير محددة" }
        val mech = selectedSciMechanism.ifBlank { "غير محددة" }
        val contra = selectedSciContraindications.ifBlank { "غير محددة" }

        infoCol.addView(TextView(this).apply {
            text = "🏷️ التصنيف: $cls"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(textPrimary)
            setPadding(0, 0, 0, 5)
        })
        infoCol.addView(TextView(this).apply {
            text = "💊 الأسماء التجارية: $brandsSum"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(accentColor)
            setPadding(0, 0, 0, 5)
        })

        topRow.addView(sciImg)
        topRow.addView(infoCol)
        banner.addView(topRow)

        banner.addView(TextView(this).apply {
            text = "📋 دواعي الاستخدام: $ind"
            textSize = 13f
            setTextColor(textPrimary)
            setPadding(0, 0, 0, 6)
        })
        banner.addView(TextView(this).apply {
            text = "⚙️ آلية العمل: $mech"
            textSize = 13f
            setTextColor(accentColor)
            setPadding(0, 0, 0, 6)
        })
        banner.addView(TextView(this).apply {
            text = "⛔ موانع الاستخدام: $contra"
            textSize = 13f
            setTextColor(dangerColor)
            setPadding(0, 0, 0, 10)
        })

        val editInfoBtn = Button(this).apply {
            text = "✏️ تعديل التصنيف / الأسماء التجارية / صورة الصنف"
            textSize = 12f
            setTextColor(textPrimary)
            background = roundBg(imgBgColor, 14f)
            setOnClickListener { showEditScientificInfoDialog() }
        }
        banner.addView(editInfoBtn)
        mainContainer.addView(banner)
    }

    private fun buildScientificImagePickerSection(
        initialPath: String?,
        onPathChanged: (String?) -> Unit
    ): LinearLayout {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 12, 0, 8)
        }
        val preview = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(280, 220).apply {
                gravity = Gravity.CENTER
                bottomMargin = 8
            }
            scaleType = ImageView.ScaleType.FIT_CENTER
            setBackgroundColor(imgBgColor)
            if (initialPath != null && File(initialPath).exists()) {
                setImageBitmap(BitmapFactory.decodeFile(initialPath))
            }
        }
        activeSciDialogPreview = preview
        activeSciDialogImagePath = initialPath

        val btns = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val camBtn = Button(this).apply {
            text = "📷 تصوير الصنف"
            setOnClickListener {
                imageTargetIsScientific = true
                startActivityForResult(Intent(MediaStore.ACTION_IMAGE_CAPTURE), REQ_CAMERA)
            }
        }
        val galBtn = Button(this).apply {
            text = "🖼️ صورة الصنف"
            setOnClickListener {
                imageTargetIsScientific = true
                startActivityForResult(
                    Intent(Intent.ACTION_PICK, MediaStore.Images.Media.EXTERNAL_CONTENT_URI),
                    REQ_PICK_IMAGE
                )
            }
        }
        val clearBtn = Button(this).apply {
            text = "✖"
            setOnClickListener {
                activeSciDialogImagePath = null
                preview.setImageDrawable(null)
                onPathChanged(null)
            }
        }
        btns.addView(camBtn)
        btns.addView(galBtn)
        btns.addView(clearBtn)

        box.addView(preview)
        box.addView(btns)
        return box
    }

    private fun showEditScientificInfoDialog() {
        var dialogImgPath = selectedSciImagePath

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 20, 32, 12)
        }
        val classInput = EditText(this).apply {
            hint = "التصنيف (العائلة والجيل)"
            setText(selectedSciClassification)
        }
        val brandsInput = EditText(this).apply {
            hint = "الأسماء التجارية (مفصولة بفاصلة أو سطر)"
            setText(selectedSciBrandsSummary)
        }
        val indInput = EditText(this).apply {
            hint = "دواعي الاستخدام"
            setText(selectedSciIndications)
        }
        val mechInput = EditText(this).apply {
            hint = "آلية العمل"
            setText(selectedSciMechanism)
        }
        val contraInput = EditText(this).apply {
            hint = "موانع الاستخدام"
            setText(selectedSciContraindications)
        }
        val fetchBtn = Button(this).apply {
            text = "🌐 جلب تلقائي + التصنيف والجيل"
            setOnClickListener {
                fetchOpenFdaInfo(selectedSciName, classInput, indInput, mechInput, contraInput, this)
            }
        }
        val imgSection = buildScientificImagePickerSection(dialogImgPath) { dialogImgPath = it }

        box.addView(fetchBtn)
        box.addView(classInput)
        box.addView(brandsInput)
        box.addView(indInput)
        box.addView(mechInput)
        box.addView(contraInput)
        box.addView(imgSection)

        AlertDialog.Builder(this)
            .setTitle("معلومات $selectedSciName")
            .setView(box)
            .setPositiveButton("حفظ") { _, _ ->
                selectedSciClassification = classInput.text.toString().trim()
                selectedSciBrandsSummary = brandsInput.text.toString().trim()
                selectedSciIndications = indInput.text.toString().trim()
                selectedSciMechanism = mechInput.text.toString().trim()
                selectedSciContraindications = contraInput.text.toString().trim()
                selectedSciImagePath = activeSciDialogImagePath ?: dialogImgPath

                val cv = ContentValues().apply {
                    put("classification", selectedSciClassification)
                    put("brands_summary", selectedSciBrandsSummary)
                    put("indications", selectedSciIndications)
                    put("mechanism", selectedSciMechanism)
                    put("contraindications", selectedSciContraindications)
                    put("image_path", selectedSciImagePath)
                }
                db.writableDatabase.update(
                    "scientific_names", cv, "id=?", arrayOf(selectedSciId.toString())
                )
                refreshCurrentView()
                toast("تم حفظ المعلومات وصورة الصنف")
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun loadCategories() {
        val c = db.readableDatabase.rawQuery(
            """SELECT c.id, c.name, COUNT(s.id) as cnt
               FROM categories c LEFT JOIN scientific_names s ON c.id = s.category_id
               GROUP BY c.id ORDER BY c.name""", null
        )
        if (c.count == 0) addEmptyHint("لا توجد عائلات بعد. اضغط (+ إضافة) أو استورد ملف JSON.")
        while (c.moveToNext()) {
            val id = c.getLong(0)
            val name = c.getString(1)
            val count = c.getInt(2)
            val card = makeCard(name, "عدد الأصناف: $count", null) {
                selectedCatId = id
                selectedCatName = name
                currentLevel = 1
                refreshCurrentView()
            }
            if (editMode) {
                addDeleteButton(card) {
                    confirmDelete("حذف العائلة ($name) وكل ما تحتها؟") {
                        db.writableDatabase.delete("categories", "id=?", arrayOf(id.toString()))
                        refreshCurrentView()
                    }
                }
            }
            mainContainer.addView(card)
        }
        c.close()
    }

    private fun loadScientificNames(catId: Long) {
        val c = db.readableDatabase.rawQuery(
            """SELECT s.id, s.name, s.classification, s.brands_summary, s.indications, s.mechanism, s.contraindications, s.image_path, COUNT(b.id) as cnt
               FROM scientific_names s LEFT JOIN brands b ON s.id = b.sci_id
               WHERE s.category_id = ?
               GROUP BY s.id ORDER BY s.name""", arrayOf(catId.toString())
        )
        if (c.count == 0) addEmptyHint("لا توجد أصناف هنا. اضغط (+ إضافة).")
        while (c.moveToNext()) {
            val id = c.getLong(0)
            val name = c.getString(1)
            val cls = c.getString(2) ?: ""
            val brandsSum = c.getString(3) ?: ""
            val ind = c.getString(4) ?: ""
            val mech = c.getString(5) ?: ""
            val contra = c.getString(6) ?: ""
            val imgPath = c.getString(7)
            val count = c.getInt(8)

            val sub = buildString {
                append("البدائل: $count")
                if (brandsSum.isNotBlank()) append(" • تجاري: $brandsSum")
                else if (cls.isNotBlank()) append(" • $cls")
            }
            val card = makeCard(name, sub, imgPath) {
                selectedSciId = id
                selectedSciName = name
                selectedSciClassification = cls
                selectedSciBrandsSummary = brandsSum
                selectedSciIndications = ind
                selectedSciMechanism = mech
                selectedSciContraindications = contra
                selectedSciImagePath = imgPath
                currentLevel = 2
                refreshCurrentView()
            }
            if (editMode) {
                addDeleteButton(card) {
                    confirmDelete("حذف الصنف ($name) وبدائله؟") {
                        db.writableDatabase.delete("scientific_names", "id=?", arrayOf(id.toString()))
                        if (imgPath != null) File(imgPath).delete()
                        refreshCurrentView()
                    }
                }
            }
            mainContainer.addView(card)
        }
        c.close()
    }

    private fun loadBrands(sciId: Long) {
        val c = db.readableDatabase.rawQuery(
            "SELECT id, name, strength, form, notes, image_path FROM brands WHERE sci_id = ? ORDER BY name",
            arrayOf(sciId.toString())
        )
        if (c.count == 0) addEmptyHint("لا توجد بدائل تفصيلية مسجلة بعد. يمكنك كتابة الأسماء التجارية في البانر أعلاه أو إضافة بديل بصورة.")
        while (c.moveToNext()) {
            val id = c.getLong(0)
            val name = c.getString(1)
            val strength = c.getString(2) ?: ""
            val form = c.getString(3) ?: ""
            val notes = c.getString(4) ?: ""
            val imgPath = c.getString(5)

            val card = makeBrandCard(name, "$strength  $form".trim(), notes, imgPath,
                onClick = {
                    if (imgPath != null && File(imgPath).exists()) {
                        showImageEditorDialog(name, selectedSciName, imgPath, persistChanges = true) {
                            refreshCurrentView()
                        }
                    } else {
                        toast("لا توجد صورة لهذا الدواء")
                    }
                },
                onShare = {
                    shareBrandImage(
                        name,
                        selectedSciName,
                        "$strength $form".trim(),
                        imgPath,
                        selectedSciClassification,
                        selectedSciBrandsSummary,
                        selectedSciIndications,
                        selectedSciMechanism,
                        selectedSciContraindications
                    )
                }
            )
            if (editMode) {
                addDeleteButton(card) {
                    confirmDelete("حذف الدواء التجاري ($name)؟") {
                        db.writableDatabase.delete("brands", "id=?", arrayOf(id.toString()))
                        if (imgPath != null) File(imgPath).delete()
                        refreshCurrentView()
                    }
                }
            }
            mainContainer.addView(card)
        }
        c.close()
    }

    private fun showSearchResults(query: String) {
        mainContainer.removeAllViews()
        val like = "%$query%"
        val c = db.readableDatabase.rawQuery("""
            SELECT b.name, b.strength, b.form, b.image_path,
                   s.id, s.name, s.classification, s.brands_summary, s.indications, s.mechanism, s.contraindications, s.image_path, cat.name
            FROM brands b
            JOIN scientific_names s ON b.sci_id = s.id
            JOIN categories cat ON s.category_id = cat.id
            WHERE b.name LIKE ? OR s.name LIKE ? OR s.brands_summary LIKE ? OR s.classification LIKE ? OR s.indications LIKE ?
            ORDER BY s.name, b.name
        """, arrayOf(like, like, like, like, like))

        if (c.count == 0) {
            addEmptyHint("لا توجد نتائج مطابقة لـ \"$query\"")
        } else {
            while (c.moveToNext()) {
                val bName = c.getString(0)
                val strength = c.getString(1) ?: ""
                val form = c.getString(2) ?: ""
                val imgPath = c.getString(3)
                val sciId = c.getLong(4)
                val sciName = c.getString(5)
                val cls = c.getString(6) ?: ""
                val brandsSum = c.getString(7) ?: ""
                val ind = c.getString(8) ?: ""
                val mech = c.getString(9) ?: ""
                val contra = c.getString(10) ?: ""
                val sciImg = c.getString(11)
                val catName = c.getString(12)

                val sub = buildString {
                    if ("$strength $form".isNotBlank()) append("$strength $form • ")
                    append("العلمي: $sciName ($catName)")
                    if (cls.isNotBlank()) append(" • $cls")
                }
                val card = makeBrandCard(bName, sub, "اضغط لعرض كل البدائل", imgPath,
                    onClick = {
                        selectedSciId = sciId
                        selectedSciName = sciName
                        selectedSciClassification = cls
                        selectedSciBrandsSummary = brandsSum
                        selectedSciIndications = ind
                        selectedSciMechanism = mech
                        selectedSciContraindications = contra
                        selectedSciImagePath = sciImg
                        currentLevel = 2
                        searchBar.setText("")
                        refreshCurrentView()
                    },
                    onShare = {
                        shareBrandImage(bName, sciName, "$strength $form".trim(), imgPath, cls, brandsSum, ind, mech, contra)
                    }
                )
                mainContainer.addView(card)
            }
        }
        c.close()
    }

    private fun handleAddAction() {
        when (currentLevel) {
            0 -> showSimpleInputDialog("إضافة عائلة علاجية", "مثال: مضادات حيوية") { name ->
                val cv = ContentValues().apply { put("name", name) }
                val res = db.writableDatabase.insert("categories", null, cv)
                if (res == -1L) toast("هذه العائلة موجودة مسبقاً!")
                else refreshCurrentView()
            }
            1 -> showAddScientificDialog()
            2 -> showAddBrandDialog()
        }
    }

    private fun showAddScientificDialog() {
        var dialogImgPath: String? = null
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 20, 32, 12)
        }
        val nameInput = EditText(this).apply { hint = "الاسم العلمي (إجباري - مثال: Amoxicillin)" }
        val classInput = EditText(this).apply { hint = "التصنيف (العائلة والجيل)" }
        val brandsInput = EditText(this).apply { hint = "الأسماء التجارية (مثال: أوجمنتين، كلافوكس)" }
        val indInput = EditText(this).apply { hint = "دواعي الاستخدام" }
        val mechInput = EditText(this).apply { hint = "آلية العمل" }
        val contraInput = EditText(this).apply { hint = "موانع الاستخدام" }

        val fetchBtn = Button(this).apply {
            text = "🌐 جلب تلقائي + التصنيف والجيل"
            setOnClickListener {
                val sciName = nameInput.text.toString().trim()
                if (sciName.isEmpty()) {
                    toast("اكتب الاسم العلمي أولاً")
                    return@setOnClickListener
                }
                fetchOpenFdaInfo(sciName, classInput, indInput, mechInput, contraInput, this)
            }
        }
        val imgSection = buildScientificImagePickerSection(null) { dialogImgPath = it }

        box.addView(nameInput)
        box.addView(fetchBtn)
        box.addView(classInput)
        box.addView(brandsInput)
        box.addView(indInput)
        box.addView(mechInput)
        box.addView(contraInput)
        box.addView(imgSection)

        AlertDialog.Builder(this)
            .setTitle("إضافة صنف (اسم علمي)")
            .setView(box)
            .setPositiveButton("حفظ") { _, _ ->
                val name = nameInput.text.toString().trim()
                if (name.isEmpty()) {
                    toast("الرجاء كتابة الاسم العلمي")
                    return@setPositiveButton
                }
                val finalImg = activeSciDialogImagePath ?: dialogImgPath
                val cv = ContentValues().apply {
                    put("category_id", selectedCatId)
                    put("name", name)
                    put("classification", classInput.text.toString().trim())
                    put("brands_summary", brandsInput.text.toString().trim())
                    put("indications", indInput.text.toString().trim())
                    put("mechanism", mechInput.text.toString().trim())
                    put("contraindications", contraInput.text.toString().trim())
                    put("image_path", finalImg)
                }
                val res = db.writableDatabase.insert("scientific_names", null, cv)
                if (res == -1L) toast("هذا الاسم العلمي موجود مسبقاً (يمنع التكرار)!")
                else refreshCurrentView()
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun resolveGenericQuery(rawName: String): String {
        val cleaned = rawName.trim()
        arabicToGenericMap[cleaned]?.let { return it }
        val normalized = cleaned.replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا')
        return arabicToGenericMap[normalized] ?: cleaned
    }

    private fun inferClassification(queryName: String, item: JSONObject): String {
        val lower = queryName.lowercase(Locale.US)
        localClassMap.entries.firstOrNull { (k, _) -> lower.contains(k) }?.let { return it.value }

        val openFda = item.optJSONObject("openfda")
        val classes = mutableListOf<String>()
        for (key in listOf("pharm_class_epc", "pharm_class_pe", "pharm_class_cs")) {
            val arr = openFda?.optJSONArray(key) ?: continue
            for (i in 0 until arr.length()) {
                val v = arr.optString(i, "").replace(Regex("\\s*\\[[^]]*\\]"), "").trim()
                if (v.isNotBlank() && v !in classes) classes.add(v)
            }
        }
        val joined = classes.take(2).joinToString(" / ")
        return if (joined.isNotBlank()) translateEnToAr(joined) ?: joined else ""
    }

    private fun fetchOpenFdaInfo(
        sciName: String,
        classInput: EditText,
        indInput: EditText,
        mechInput: EditText,
        contraInput: EditText,
        button: Button
    ) {
        val queryName = resolveGenericQuery(sciName)
        button.isEnabled = false
        val prevText = button.text
        button.text = "⏳ جارٍ الجلب..."

        Thread {
            var resultClass = ""
            var resultInd = ""
            var resultMech = ""
            var resultContra = ""
            var translatedCount = 0
            var errorMsg: String? = null

            try {
                val encoded = URLEncoder.encode("\"$queryName\"", "UTF-8")
                val urlStr =
                    "https://api.fda.gov/drug/label.json?search=(openfda.generic_name:$encoded+OR+openfda.substance_name:$encoded)&limit=1"
                val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 20000
                    readTimeout = 20000
                }

                if (conn.responseCode == 200) {
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    val results = JSONObject(body).optJSONArray("results")
                    if (results != null && results.length() > 0) {
                        val item = results.getJSONObject(0)
                        resultClass = inferClassification(queryName, item)

                        val rawInd = extractFdaField(item, "indications_and_usage")
                        val rawMech = extractFdaField(item, "mechanism_of_action")
                        val rawContra = extractFdaField(item, "contraindications")

                        if (rawInd.isNotBlank()) {
                            val tr = translateEnToAr(rawInd)
                            resultInd = tr ?: rawInd
                            if (tr != null) translatedCount++
                        }
                        if (rawMech.isNotBlank()) {
                            val tr = translateEnToAr(rawMech)
                            resultMech = tr ?: rawMech
                            if (tr != null) translatedCount++
                        }
                        if (rawContra.isNotBlank()) {
                            val tr = translateEnToAr(rawContra)
                            resultContra = tr ?: rawContra
                            if (tr != null) translatedCount++
                        }
                    } else {
                        errorMsg = "لم يتم العثور على سجل مطابق لـ $queryName"
                    }
                } else {
                    errorMsg = "تعذر الوصول للمصدر (رمز ${conn.responseCode})"
                }
                conn.disconnect()
            } catch (e: Exception) {
                errorMsg = "خطأ: ${e.javaClass.simpleName} - ${e.message ?: "تحقق من الإنترنت"}"
            }

            runOnUiThread {
                button.isEnabled = true
                button.text = prevText

                if (errorMsg != null) {
                    toast(errorMsg)
                } else {
                    if (resultClass.isNotBlank()) classInput.setText(resultClass)
                    if (resultInd.isNotBlank()) indInput.setText(resultInd)
                    if (resultMech.isNotBlank()) mechInput.setText(resultMech)
                    if (resultContra.isNotBlank()) contraInput.setText(resultContra)

                    if (translatedCount > 0) {
                        toast("تم الجلب والتصنيف — راجع قبل الحفظ")
                    } else {
                        toast("تم الجلب (تعذرت الترجمة على الشبكة الحالية)")
                    }
                }
            }
        }.start()
    }

    private fun extractFdaField(item: JSONObject, key: String): String {
        val arr = item.optJSONArray(key) ?: return ""
        var text = arr.optString(0, "")
            .replace(Regex("(?i)^\\s*\\d+\\s*(INDICATIONS AND USAGE|MECHANISM OF ACTION|CONTRAINDICATIONS)\\s*"), "")
            .replace("\\s+".toRegex(), " ")
            .trim()
        if (text.length > 480) text = text.take(480) + "..."
        return text
    }

    private fun translateEnToAr(text: String): String? {
        return try {
            val chunks = splitTextForTranslation(text, 420)
            val translatedChunks = mutableListOf<String>()

            for (chunk in chunks) {
                val q = URLEncoder.encode(chunk, "UTF-8")
                val url = URL("https://api.mymemory.translated.net/get?q=$q&langpair=en|ar")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 12000
                    readTimeout = 12000
                }
                if (conn.responseCode == 200) {
                    val jsonStr = conn.inputStream.bufferedReader().use { it.readText() }
                    val translated = JSONObject(jsonStr)
                        .optJSONObject("responseData")
                        ?.optString("translatedText", "")
                        ?.trim()
                    conn.disconnect()
                    if (!translated.isNullOrBlank()) {
                        translatedChunks.add(translated)
                    } else {
                        return null
                    }
                } else {
                    conn.disconnect()
                    return null
                }
            }
            translatedChunks.joinToString(" ")
        } catch (_: Exception) {
            null
        }
    }

    private fun splitTextForTranslation(text: String, maxLen: Int): List<String> {
        if (text.length <= maxLen) return listOf(text)
        val out = mutableListOf<String>()
        var idx = 0
        while (idx < text.length) {
            val end = minOf(idx + maxLen, text.length)
            var cut = end
            if (end < text.length) {
                val space = text.lastIndexOf(' ', end)
                if (space > idx + 60) cut = space
            }
            out.add(text.substring(idx, cut).trim())
            idx = cut
        }
        return out.filter { it.isNotEmpty() }
    }

    private fun showAddBrandDialog() {
        imageTargetIsScientific = false
        tempImagePath = null
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 24, 32, 16)
        }

        val nameInput = EditText(this).apply { hint = "الاسم التجاري (إجباري)" }
        val strengthInput = EditText(this).apply { hint = "التركيز (مثال: 500mg)" }
        val formInput = EditText(this).apply { hint = "الشكل الدوائي (حبوب / شراب / إبر)" }
        val notesInput = EditText(this).apply { hint = "ملاحظات سريعة (اختياري)" }

        val preview = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(280, 280).apply {
                gravity = Gravity.CENTER
                topMargin = 16
            }
            scaleType = ImageView.ScaleType.FIT_CENTER
            setBackgroundColor(imgBgColor)
        }
        tempImageView = preview

        val imgBtns = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val camBtn = Button(this).apply {
            text = "📷 تصوير"
            setOnClickListener {
                imageTargetIsScientific = false
                startActivityForResult(Intent(MediaStore.ACTION_IMAGE_CAPTURE), REQ_CAMERA)
            }
        }
        val galBtn = Button(this).apply {
            text = "🖼️ من المعرض"
            setOnClickListener {
                imageTargetIsScientific = false
                startActivityForResult(
                    Intent(Intent.ACTION_PICK, MediaStore.Images.Media.EXTERNAL_CONTENT_URI),
                    REQ_PICK_IMAGE
                )
            }
        }
        imgBtns.addView(camBtn)
        imgBtns.addView(galBtn)

        val transformRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val rotLeftBtn = Button(this).apply {
            text = "↺ 90°"
            setOnClickListener { transformTempImage(rotateDeg = -90f) }
        }
        val rotRightBtn = Button(this).apply {
            text = "↻ 90°"
            setOnClickListener { transformTempImage(rotateDeg = 90f) }
        }
        val flipHBtn = Button(this).apply {
            text = "⇄ قلب"
            setOnClickListener { transformTempImage(flipX = true) }
        }
        val flipVBtn = Button(this).apply {
            text = "⇅ قلب"
            setOnClickListener { transformTempImage(flipY = true) }
        }
        transformRow.addView(rotLeftBtn)
        transformRow.addView(rotRightBtn)
        transformRow.addView(flipHBtn)
        transformRow.addView(flipVBtn)

        layout.addView(nameInput)
        layout.addView(strengthInput)
        layout.addView(formInput)
        layout.addView(notesInput)
        layout.addView(imgBtns)
        layout.addView(preview)
        layout.addView(transformRow)

        AlertDialog.Builder(this)
            .setTitle("إضافة بديل تجاري")
            .setView(layout)
            .setPositiveButton("حفظ") { _, _ ->
                val bName = nameInput.text.toString().trim()
                if (bName.isEmpty()) {
                    toast("الرجاء كتابة الاسم التجاري")
                    return@setPositiveButton
                }
                val cv = ContentValues().apply {
                    put("sci_id", selectedSciId)
                    put("name", bName)
                    put("strength", strengthInput.text.toString().trim())
                    put("form", formInput.text.toString().trim())
                    put("notes", notesInput.text.toString().trim())
                    put("image_path", tempImagePath)
                }
                db.writableDatabase.insert("brands", null, cv)
                refreshCurrentView()
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun transformTempImage(rotateDeg: Float = 0f, flipX: Boolean = false, flipY: Boolean = false) {
        val path = tempImagePath ?: run {
            toast("اختر صورة أولاً")
            return
        }
        val original = BitmapFactory.decodeFile(path) ?: return
        val transformed = applyTransform(original, rotateDeg, flipX, flipY)
        saveBitmapToFile(transformed, File(path))
        tempImageView?.setImageBitmap(transformed)
    }

    private fun showImageEditorDialog(
        brandName: String,
        sciName: String,
        imagePath: String,
        persistChanges: Boolean,
        onSaved: (() -> Unit)? = null
    ) {
        var currentBitmap = BitmapFactory.decodeFile(imagePath) ?: return
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 20, 24, 12)
        }

        val imageView = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 620
            )
            scaleType = ImageView.ScaleType.FIT_CENTER
            setImageBitmap(currentBitmap)
        }

        val row1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val rotLeft = Button(this).apply {
            text = "↺ يسار 90°"
            setOnClickListener {
                currentBitmap = applyTransform(currentBitmap, rotateDeg = -90f)
                imageView.setImageBitmap(currentBitmap)
            }
        }
        val rotRight = Button(this).apply {
            text = "↻ يمين 90°"
            setOnClickListener {
                currentBitmap = applyTransform(currentBitmap, rotateDeg = 90f)
                imageView.setImageBitmap(currentBitmap)
            }
        }
        row1.addView(rotLeft)
        row1.addView(rotRight)

        val row2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val flipH = Button(this).apply {
            text = "⇄ قلب أفقي"
            setOnClickListener {
                currentBitmap = applyTransform(currentBitmap, flipX = true)
                imageView.setImageBitmap(currentBitmap)
            }
        }
        val flipV = Button(this).apply {
            text = "⇅ قلب رأسي"
            setOnClickListener {
                currentBitmap = applyTransform(currentBitmap, flipY = true)
                imageView.setImageBitmap(currentBitmap)
            }
        }
        row2.addView(flipH)
        row2.addView(flipV)

        container.addView(imageView)
        container.addView(row1)
        container.addView(row2)

        AlertDialog.Builder(this)
            .setTitle(brandName)
            .setView(container)
            .setPositiveButton("حفظ التعديل") { _, _ ->
                if (persistChanges) {
                    saveBitmapToFile(currentBitmap, File(imagePath))
                    onSaved?.invoke() ?: refreshCurrentView()
                    toast("تم حفظ تعديل الصورة")
                }
            }
            .setNeutralButton("مشاركة") { _, _ ->
                if (persistChanges) saveBitmapToFile(currentBitmap, File(imagePath))
                shareBrandImage(
                    brandName,
                    sciName,
                    "",
                    imagePath,
                    selectedSciClassification,
                    selectedSciBrandsSummary,
                    selectedSciIndications,
                    selectedSciMechanism,
                    selectedSciContraindications
                )
            }
            .setNegativeButton("إغلاق", null)
            .show()
    }

    private fun applyTransform(src: Bitmap, rotateDeg: Float = 0f, flipX: Boolean = false, flipY: Boolean = false): Bitmap {
        val matrix = Matrix().apply {
            if (rotateDeg != 0f) postRotate(rotateDeg)
            if (flipX || flipY) {
                postScale(if (flipX) -1f else 1f, if (flipY) -1f else 1f)
            }
        }
        return Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
    }

    private fun saveBitmapToFile(bitmap: Bitmap, file: File) {
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 78, out)
        }
    }

    private fun shareBrandImage(
        brandName: String,
        sciName: String,
        details: String,
        imgPath: String?,
        classification: String = "",
        brandsSummary: String = "",
        indications: String = "",
        mechanism: String = "",
        contraindications: String = ""
    ) {
        val textSummary = buildString {
            append("الدواء: $brandName")
            if (sciName.isNotEmpty()) append("\nالاسم العلمي: $sciName")
            if (classification.isNotEmpty()) append("\nالتصنيف: $classification")
            if (brandsSummary.isNotEmpty()) append("\nالأسماء التجارية: $brandsSummary")
            if (details.isNotEmpty()) append("\n$details")
            if (indications.isNotEmpty()) append("\nدواعي الاستخدام: $indications")
            if (mechanism.isNotEmpty()) append("\nآلية العمل: $mechanism")
            if (contraindications.isNotEmpty()) append("\nموانع الاستخدام: $contraindications")
        }

        val intent = Intent(Intent.ACTION_SEND).apply {
            putExtra(Intent.EXTRA_TEXT, textSummary)
            if (imgPath != null && File(imgPath).exists()) {
                val uri = FileProvider.getUriForFile(
                    this@MainActivity,
                    "${packageName}.fileprovider",
                    File(imgPath)
                )
                type = "image/jpeg"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } else {
                type = "text/plain"
            }
        }
        startActivity(Intent.createChooser(intent, "مشاركة الدواء / الصورة"))
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data == null) return
        try {
            when (requestCode) {
                REQ_IMPORT_JSON -> {
                    val uri: Uri = data.data ?: return
                    importCatalogFromUri(uri)
                }
                REQ_CAMERA, REQ_PICK_IMAGE -> {
                    val bitmap: Bitmap? = when (requestCode) {
                        REQ_CAMERA -> data.extras?.get("data") as? Bitmap
                        REQ_PICK_IMAGE -> {
                            val uri: Uri = data.data ?: return
                            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                        }
                        else -> null
                    }
                    bitmap?.let {
                        val prefix = if (imageTargetIsScientific) "sci_" else "med_"
                        val file = File(filesDir, "$prefix${System.currentTimeMillis()}.jpg")
                        saveBitmapToFile(it, file)
                        if (imageTargetIsScientific) {
                            activeSciDialogImagePath = file.absolutePath
                            activeSciDialogPreview?.setImageBitmap(it)
                        } else {
                            tempImagePath = file.absolutePath
                            tempImageView?.setImageBitmap(it)
                        }
                    }
                }
            }
        } catch (_: Exception) {
            toast("تعذر إتمام العملية")
        }
    }

    private fun importCatalogFromUri(uri: Uri) {
        val wdb = db.writableDatabase
        var addedCats = 0
        var addedSci = 0
        var updatedSci = 0
        var skippedSci = 0
        var addedBrands = 0

        try {
            val rawText = contentResolver.openInputStream(uri)?.use { input ->
                input.bufferedReader().use { it.readText() }
            } ?: run {
                toast("تعذر قراءة الملف")
                return
            }

            val root = JSONObject(rawText)
            val categoriesArr = root.optJSONArray("categories") ?: JSONArray()

            wdb.beginTransaction()
            try {
                for (i in 0 until categoriesArr.length()) {
                    val catObj = categoriesArr.optJSONObject(i) ?: continue
                    val catName = catObj.optString("name", "").trim()
                    if (catName.isEmpty()) continue

                    var catId = findIdByName(wdb, "categories", catName)
                    if (catId == -1L) {
                        val cv = ContentValues().apply { put("name", catName) }
                        catId = wdb.insertWithOnConflict("categories", null, cv, SQLiteDatabase.CONFLICT_IGNORE)
                        if (catId != -1L) addedCats++
                        else catId = findIdByName(wdb, "categories", catName)
                    }
                    if (catId == -1L) continue

                    val sciArr = catObj.optJSONArray("scientific_names") ?: JSONArray()
                    for (j in 0 until sciArr.length()) {
                        val sciObj = sciArr.optJSONObject(j) ?: continue
                        val sciName = sciObj.optString("name", "").trim()
                        if (sciName.isEmpty()) continue

                        val classification = sciObj.optString("classification", "").trim()
                        val brandsSummary = sciObj.optString("brands_summary", "").trim()
                        val indications = sciObj.optString("indications", "").trim()
                        val mechanism = sciObj.optString("mechanism", "").trim()
                        val contraindications = sciObj.optString("contraindications", "").trim()

                        var sciId = findIdByName(wdb, "scientific_names", sciName)
                        if (sciId == -1L) {
                            val cv = ContentValues().apply {
                                put("category_id", catId)
                                put("name", sciName)
                                put("classification", classification)
                                put("brands_summary", brandsSummary)
                                put("indications", indications)
                                put("mechanism", mechanism)
                                put("contraindications", contraindications)
                            }
                            sciId = wdb.insertWithOnConflict("scientific_names", null, cv, SQLiteDatabase.CONFLICT_IGNORE)
                            if (sciId != -1L) addedSci++
                            else sciId = findIdByName(wdb, "scientific_names", sciName)
                        } else {
                            val existing = getScientificRow(wdb, sciId)
                            val patch = ContentValues().apply {
                                if (existing.classification.isBlank() && classification.isNotBlank()) put("classification", classification)
                                if (existing.brandsSummary.isBlank() && brandsSummary.isNotBlank()) put("brands_summary", brandsSummary)
                                if (existing.indications.isBlank() && indications.isNotBlank()) put("indications", indications)
                                if (existing.mechanism.isBlank() && mechanism.isNotBlank()) put("mechanism", mechanism)
                                if (existing.contraindications.isBlank() && contraindications.isNotBlank()) put("contraindications", contraindications)
                            }
                            if (patch.size() > 0) {
                                wdb.update("scientific_names", patch, "id=?", arrayOf(sciId.toString()))
                                updatedSci++
                            } else {
                                skippedSci++
                            }
                        }

                        if (sciId == -1L) continue

                        val brandsArr = sciObj.optJSONArray("brands") ?: JSONArray()
                        for (k in 0 until brandsArr.length()) {
                            val bObj = brandsArr.optJSONObject(k) ?: continue
                            val bName = bObj.optString("name", "").trim()
                            if (bName.isEmpty()) continue
                            if (!brandExists(wdb, sciId, bName)) {
                                val bCv = ContentValues().apply {
                                    put("sci_id", sciId)
                                    put("name", bName)
                                    put("strength", bObj.optString("strength", "").trim())
                                    put("form", bObj.optString("form", "").trim())
                                    put("notes", bObj.optString("notes", "").trim())
                                    put("image_path", null as String?)
                                }
                                if (wdb.insert("brands", null, bCv) != -1L) addedBrands++
                            }
                        }
                    }
                }
                wdb.setTransactionSuccessful()
            } finally {
                wdb.endTransaction()
            }

            refreshCurrentView()
            AlertDialog.Builder(this)
                .setTitle("نتيجة الاستيراد")
                .setMessage(
                    "عائلات جديدة: $addedCats\n" +
                    "أصناف جديدة: $addedSci\n" +
                    "أصناف مُكمّلة: $updatedSci\n" +
                    "مكررة بدون تغيير: $skippedSci\n" +
                    "بدائل تجارية مضافة: $addedBrands"
                )
                .setPositiveButton("حسناً", null)
                .show()
        } catch (_: Exception) {
            toast("فشل الاستيراد: تأكد من صيغة JSON")
        }
    }

    private fun findIdByName(db: SQLiteDatabase, table: String, name: String): Long {
        val c = db.rawQuery(
            "SELECT id FROM $table WHERE LOWER(name) = LOWER(?) LIMIT 1",
            arrayOf(name)
        )
        return c.use { if (it.moveToFirst()) it.getLong(0) else -1L }
    }

    private fun getScientificRow(db: SQLiteDatabase, sciId: Long): SciInfoRow {
        val c = db.rawQuery(
            "SELECT classification, brands_summary, indications, mechanism, contraindications, image_path FROM scientific_names WHERE id=? LIMIT 1",
            arrayOf(sciId.toString())
        )
        return c.use {
            if (it.moveToFirst()) {
                SciInfoRow(
                    it.getString(0) ?: "",
                    it.getString(1) ?: "",
                    it.getString(2) ?: "",
                    it.getString(3) ?: "",
                    it.getString(4) ?: "",
                    it.getString(5)
                )
            } else SciInfoRow("", "", "", "", "", null)
        }
    }

    private fun brandExists(db: SQLiteDatabase, sciId: Long, name: String): Boolean {
        val c = db.rawQuery(
            "SELECT 1 FROM brands WHERE sci_id=? AND LOWER(name)=LOWER(?) LIMIT 1",
            arrayOf(sciId.toString(), name)
        )
        return c.use { it.moveToFirst() }
    }

    private fun exportBackupToDownloads() {
        try {
            val root = JSONObject()
            val cats = JSONArray()
            val c1 = db.readableDatabase.rawQuery("SELECT id, name FROM categories", null)
            while (c1.moveToNext()) {
                val catObj = JSONObject().put("id", c1.getLong(0)).put("name", c1.getString(1))
                val scis = JSONArray()
                val c2 = db.readableDatabase.rawQuery(
                    "SELECT id, name, classification, brands_summary, indications, mechanism, contraindications, image_path FROM scientific_names WHERE category_id=?",
                    arrayOf(c1.getLong(0).toString())
                )
                while (c2.moveToNext()) {
                    val imgFile = c2.getString(7)?.let { File(it).name } ?: ""
                    val sciObj = JSONObject()
                        .put("id", c2.getLong(0))
                        .put("name", c2.getString(1))
                        .put("classification", c2.getString(2) ?: "")
                        .put("brands_summary", c2.getString(3) ?: "")
                        .put("indications", c2.getString(4) ?: "")
                        .put("mechanism", c2.getString(5) ?: "")
                        .put("contraindications", c2.getString(6) ?: "")
                        .put("image_file", imgFile)
                    val brands = JSONArray()
                    val c3 = db.readableDatabase.rawQuery(
                        "SELECT name, strength, form, notes FROM brands WHERE sci_id=?",
                        arrayOf(c2.getLong(0).toString())
                    )
                    while (c3.moveToNext()) {
                        brands.put(
                            JSONObject()
                                .put("name", c3.getString(0))
                                .put("strength", c3.getString(1) ?: "")
                                .put("form", c3.getString(2) ?: "")
                                .put("notes", c3.getString(3) ?: "")
                        )
                    }
                    c3.close()
                    sciObj.put("brands", brands)
                    scis.put(sciObj)
                }
                c2.close()
                catObj.put("scientific_names", scis)
                cats.put(catObj)
            }
            c1.close()
            root.put("categories", cats)

            val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
            val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            val file = File(dir, "med_backup_$stamp.json")
            file.writeText(root.toString(2))
            toast("تم الحفظ في Downloads: ${file.name}")
        } catch (e: Exception) {
            toast("فشل النسخ الاحتياطي: ${e.message}")
        }
    }

    private fun makeCard(title: String, subtitle: String, imgPath: String?, onClick: () -> Unit): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundBg(cardColor, 20f)
            setPadding(24, 20, 24, 20)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 14 }
            setOnClickListener { onClick() }
        }
        if (imgPath != null) {
            val img = ImageView(this).apply {
                layoutParams = LinearLayout.LayoutParams(120, 120).apply { marginEnd = 16 }
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = roundBg(imgBgColor, 12f)
                if (File(imgPath).exists()) setImageBitmap(BitmapFactory.decodeFile(imgPath))
            }
            card.addView(img)
        }
        val textCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        textCol.addView(TextView(this).apply {
            text = title
            textSize = 18f
            setTextColor(textPrimary)
            typeface = Typeface.DEFAULT_BOLD
        })
        textCol.addView(TextView(this).apply {
            text = subtitle
            textSize = 13f
            setTextColor(textSecondary)
        })
        card.addView(textCol)
        return card
    }

    private fun makeBrandCard(
        name: String,
        subtitle: String,
        notes: String,
        imgPath: String?,
        onClick: () -> Unit,
        onShare: () -> Unit
    ): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundBg(cardColor, 20f)
            setPadding(20, 20, 20, 20)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 14 }
            setOnClickListener { onClick() }
        }
        val img = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(150, 150).apply { marginEnd = 18 }
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = roundBg(imgBgColor, 12f)
            if (imgPath != null && File(imgPath).exists()) {
                setImageBitmap(BitmapFactory.decodeFile(imgPath))
            }
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        col.addView(TextView(this).apply {
            text = name
            textSize = 17f
            setTextColor(textPrimary)
            typeface = Typeface.DEFAULT_BOLD
        })
        if (subtitle.isNotEmpty()) {
            col.addView(TextView(this).apply {
                text = subtitle
                textSize = 13f
                setTextColor(accentColor)
            })
        }
        if (notes.isNotEmpty()) {
            col.addView(TextView(this).apply {
                text = notes
                textSize = 12f
                setTextColor(textSecondary)
            })
        }
        val shareBtn = Button(this).apply {
            text = "📤"
            textSize = 14f
            setTextColor(textPrimary)
            background = roundBg(imgBgColor, 14f)
            setPadding(14, 6, 14, 6)
            setOnClickListener { onShare() }
        }
        card.addView(img)
        card.addView(col)
        card.addView(shareBtn)
        return card
    }

    private fun addDeleteButton(card: LinearLayout, onDelete: () -> Unit) {
        val del = Button(this).apply {
            text = "حذف"
            textSize = 12f
            setTextColor(Color.WHITE)
            background = roundBg(dangerColor, 14f)
            setOnClickListener { onDelete() }
        }
        card.addView(del)
    }

    private fun addEmptyHint(msg: String) {
        mainContainer.addView(TextView(this).apply {
            text = msg
            setTextColor(textSecondary)
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(24, 60, 24, 24)
        })
    }

    private fun showSimpleInputDialog(title: String, hint: String, onSave: (String) -> Unit) {
        val input = EditText(this).apply { this.hint = hint }
        AlertDialog.Builder(this)
            .setTitle(title)
            .setView(input)
            .setPositiveButton("حفظ") { _, _ ->
                val txt = input.text.toString().trim()
                if (txt.isNotEmpty()) onSave(txt)
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun confirmDelete(msg: String, onYes: () -> Unit) {
        AlertDialog.Builder(this)
            .setTitle("تأكيد الحذف")
            .setMessage(msg)
            .setPositiveButton("نعم، احذف") { _, _ -> onYes() }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun roundBg(color: Int, radius: Float): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = radius
        }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }
}
