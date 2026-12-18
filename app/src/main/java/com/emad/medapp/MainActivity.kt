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
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.*

// ==================== 1. قاعدة البيانات المحلية (SQLite) ====================
class MedDbHelper(context: Context) : SQLiteOpenHelper(context, "med_catalog.db", null, 1) {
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

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}
    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
    }
}

// ==================== 2. الواجهة والمنطق الكامل ====================
class MainActivity : Activity() {

    private lateinit var db: MedDbHelper
    private lateinit var mainContainer: LinearLayout
    private lateinit var searchBar: EditText
    private lateinit var headerTitle: TextView
    private lateinit var backBtn: Button
    private lateinit var editToggleBtn: ToggleButton

    private var currentLevel = 0 // 0=Categories, 1=Scientific, 2=Brands
    private var selectedCatId = -1L
    private var selectedCatName = ""
    private var selectedSciId = -1L
    private var selectedSciName = ""
    private var editMode = false

    // للتعامل مع الصور
    private var tempImagePath: String? = null
    private var tempImageView: ImageView? = null
    private val REQ_PICK_IMAGE = 101
    private val REQ_CAMERA = 102

    // ألوان الوضع الداكن الهادئ
    private val BG_DARK = Color.parseColor("#121212")
    private val CARD_DARK = Color.parseColor("#1E1E1E")
    private val ACCENT = Color.parseColor("#2A9D8F")
    private val TEXT_PRIMARY = Color.parseColor("#EAEAEA")
    private val TEXT_SECONDARY = Color.parseColor("#A0A0A0")
    private val DANGER = Color.parseColor("#E76F51")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        db = MedDbHelper(this)
        window.decorView.setBackgroundColor(BG_DARK)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(BG_DARK)
            setPadding(24, 32, 24, 24)
        }

        // الشريط العلوي
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, 16)
        }

        backBtn = Button(this).apply {
            text = "◀ رجوع"
            setTextColor(TEXT_PRIMARY)
            background = roundBg(CARD_DARK, 16f)
            setPadding(20, 8, 20, 8)
            visibility = View.GONE
            setOnClickListener { goBack() }
        }

        headerTitle = TextView(this).apply {
            text = "دليل الأدوية والبدائل"
            textSize = 20f
            setTextColor(TEXT_PRIMARY)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        editToggleBtn = ToggleButton(this).apply {
            textOff = "🔒 تعديل"
            textOn = "🔓 مفتوح"
            text = "🔒 تعديل"
            textSize = 12f
            setTextColor(TEXT_PRIMARY)
            background = roundBg(CARD_DARK, 16f)
            setOnCheckedChangeListener { _, isChecked ->
                editMode = isChecked
                refreshCurrentView()
            }
        }

        topBar.addView(backBtn)
        topBar.addView(headerTitle)
        topBar.addView(editToggleBtn)
        root.addView(topBar)

        // شريط البحث الفوري
        searchBar = EditText(this).apply {
            hint = "ابحث بالاسم التجاري أو العلمي..."
            setHintTextColor(TEXT_SECONDARY)
            setTextColor(TEXT_PRIMARY)
            background = roundBg(CARD_DARK, 18f)
            setPadding(28, 20, 28, 20)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 16 }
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
        root.addView(searchBar)

        // منطقة القائمة القابلة للتمرير
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }
        mainContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        scroll.addView(mainContainer)
        root.addView(scroll)

        // الشريط السفلي (إضافة + نسخ احتياطي)
        val bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 16, 0, 0)
        }

        val addBtn = Button(this).apply {
            text = "+ إضافة"
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            background = roundBg(ACCENT, 18f)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = 12
            }
            setOnClickListener { handleAddAction() }
        }

        val backupBtn = Button(this).apply {
            text = "💾 نسخ احتياطي"
            setTextColor(TEXT_PRIMARY)
            background = roundBg(CARD_DARK, 18f)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { exportBackupToDownloads() }
        }

        bottomBar.addView(addBtn)
        bottomBar.addView(backupBtn)
        root.addView(bottomBar)

        setContentView(root)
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

    // ---- عرض العائلات ----
    private fun loadCategories() {
        val c = db.readableDatabase.rawQuery(
            """SELECT c.id, c.name, COUNT(s.id) as cnt
               FROM categories c LEFT JOIN scientific_names s ON c.id = s.category_id
               GROUP BY c.id ORDER BY c.name""", null
        )
        if (c.count == 0) addEmptyHint("لا توجد عائلات بعد. اضغط (+ إضافة) لإنشاء أول عائلة.")
        while (c.moveToNext()) {
            val id = c.getLong(0)
            val name = c.getString(1)
            val count = c.getInt(2)
            val card = makeCard(name, "عدد الأسماء العلمية: $count") {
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

    // ---- عرض الأسماء العلمية ----
    private fun loadScientificNames(catId: Long) {
        val c = db.readableDatabase.rawQuery(
            """SELECT s.id, s.name, COUNT(b.id) as cnt
               FROM scientific_names s LEFT JOIN brands b ON s.id = b.sci_id
               WHERE s.category_id = ?
               GROUP BY s.id ORDER BY s.name""", arrayOf(catId.toString())
        )
        if (c.count == 0) addEmptyHint("لا توجد أسماء علمية هنا. اضغط (+ إضافة).")
        while (c.moveToNext()) {
            val id = c.getLong(0)
            val name = c.getString(1)
            val count = c.getInt(2)
            val card = makeCard(name, "البدائل التجارية المسجلة: $count") {
                selectedSciId = id
                selectedSciName = name
                currentLevel = 2
                refreshCurrentView()
            }
            if (editMode) {
                addDeleteButton(card) {
                    confirmDelete("حذف الاسم العلمي ($name) وبدائله؟") {
                        db.writableDatabase.delete("scientific_names", "id=?", arrayOf(id.toString()))
                        refreshCurrentView()
                    }
                }
            }
            mainContainer.addView(card)
        }
        c.close()
    }

    // ---- عرض البدائل التجارية + الصور ----
    private fun loadBrands(sciId: Long) {
        val c = db.readableDatabase.rawQuery(
            "SELECT id, name, strength, form, notes, image_path FROM brands WHERE sci_id = ? ORDER BY name",
            arrayOf(sciId.toString())
        )
        if (c.count == 0) addEmptyHint("لا توجد بدائل تجارية مسجلة لهذا الاسم العلمي.")
        while (c.moveToNext()) {
            val id = c.getLong(0)
            val name = c.getString(1)
            val strength = c.getString(2) ?: ""
            val form = c.getString(3) ?: ""
            val notes = c.getString(4) ?: ""
            val imgPath = c.getString(5)

            val card = makeBrandCard(name, "$strength  $form".trim(), notes, imgPath) {
                if (imgPath != null && File(imgPath).exists()) showFullImageDialog(name, imgPath)
            }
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

    // ---- البحث الفوري في الكل ----
    private fun showSearchResults(query: String) {
        mainContainer.removeAllViews()
        val like = "%$query%"
        val c = db.readableDatabase.rawQuery("""
            SELECT b.name, b.strength, b.form, b.image_path, s.id, s.name, cat.name
            FROM brands b
            JOIN scientific_names s ON b.sci_id = s.id
            JOIN categories cat ON s.category_id = cat.id
            WHERE b.name LIKE ? OR s.name LIKE ?
            ORDER BY s.name, b.name
        """, arrayOf(like, like))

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
                val catName = c.getString(6)

                val sub = "$strength $form • العلمي: $sciName ($catName)".trim()
                val card = makeBrandCard(bName, sub, "اضغط لعرض كل البدائل", imgPath) {
                    selectedSciId = sciId
                    selectedSciName = sciName
                    currentLevel = 2
                    searchBar.setText("")
                    refreshCurrentView()
                }
                mainContainer.addView(card)
            }
        }
        c.close()
    }

    // ---- أزرار الإضافة ----
    private fun handleAddAction() {
        when (currentLevel) {
            0 -> showSimpleInputDialog("إضافة عائلة علاجية", "مثال: مضادات حيوية") { name ->
                val cv = ContentValues().apply { put("name", name) }
                val res = db.writableDatabase.insert("categories", null, cv)
                if (res == -1L) toast("هذه العائلة موجودة مسبقاً!")
                else refreshCurrentView()
            }
            1 -> showSimpleInputDialog("إضافة اسم علمي", "مثال: Amoxicillin") { name ->
                val cv = ContentValues().apply {
                    put("category_id", selectedCatId)
                    put("name", name)
                }
                val res = db.writableDatabase.insert("scientific_names", null, cv)
                if (res == -1L) toast("هذا الاسم العلمي موجود مسبقاً (يمنع التكرار)!")
                else refreshCurrentView()
            }
            2 -> showAddBrandDialog()
        }
    }

    private fun showAddBrandDialog() {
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
            layoutParams = LinearLayout.LayoutParams(240, 240).apply {
                gravity = Gravity.CENTER
                topMargin = 16
            }
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(Color.DKGRAY)
        }
        tempImageView = preview

        val imgBtns = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val camBtn = Button(this).apply {
            text = "📷 تصوير"
            setOnClickListener {
                val intent = Intent(MediaStore.ACTION_IMAGE_CAPTURE)
                startActivityForResult(intent, REQ_CAMERA)
            }
        }
        val galBtn = Button(this).apply {
            text = "🖼️ من المعرض"
            setOnClickListener {
                val intent = Intent(Intent.ACTION_PICK, MediaStore.Images.Media.EXTERNAL_CONTENT_URI)
                startActivityForResult(intent, REQ_PICK_IMAGE)
            }
        }
        imgBtns.addView(camBtn)
        imgBtns.addView(galBtn)

        layout.addView(nameInput)
        layout.addView(strengthInput)
        layout.addView(formInput)
        layout.addView(notesInput)
        layout.addView(imgBtns)
        layout.addView(preview)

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

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data == null) return
        try {
            val bitmap: Bitmap? = when (requestCode) {
                REQ_CAMERA -> data.extras?.get("data") as? Bitmap
                REQ_PICK_IMAGE -> {
                    val uri: Uri = data.data ?: return
                    contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                }
                else -> null
            }
            bitmap?.let {
                val file = File(filesDir, "med_${System.currentTimeMillis()}.jpg")
                FileOutputStream(file).use { out ->
                    it.compress(Bitmap.CompressFormat.JPEG, 70, out)
                }
                tempImagePath = file.absolutePath
                tempImageView?.setImageBitmap(it)
            }
        } catch (e: Exception) {
            toast("تعذر تحميل الصورة")
        }
    }

    // ---- نسخ احتياطي JSON في مجلد Downloads ----
    private fun exportBackupToDownloads() {
        try {
            val root = JSONObject()
            val cats = JSONArray()
            val c1 = db.readableDatabase.rawQuery("SELECT id, name FROM categories", null)
            while (c1.moveToNext()) {
                val catObj = JSONObject().put("id", c1.getLong(0)).put("name", c1.getString(1))
                val scis = JSONArray()
                val c2 = db.readableDatabase.rawQuery(
                    "SELECT id, name FROM scientific_names WHERE category_id=?",
                    arrayOf(c1.getLong(0).toString())
                )
                while (c2.moveToNext()) {
                    val sciObj = JSONObject().put("id", c2.getLong(0)).put("name", c2.getString(1))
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

    // ---- أدوات مساعدة للواجهة ----
    private fun makeCard(title: String, subtitle: String, onClick: () -> Unit): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundBg(CARD_DARK, 20f)
            setPadding(28, 24, 28, 24)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 14 }
            setOnClickListener { onClick() }
        }
        val textCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        textCol.addView(TextView(this).apply {
            text = title
            textSize = 18f
            setTextColor(TEXT_PRIMARY)
            typeface = Typeface.DEFAULT_BOLD
        })
        textCol.addView(TextView(this).apply {
            text = subtitle
            textSize = 13f
            setTextColor(TEXT_SECONDARY)
        })
        card.addView(textCol)
        return card
    }

    private fun makeBrandCard(
        name: String, subtitle: String, notes: String, imgPath: String?, onClick: () -> Unit
    ): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundBg(CARD_DARK, 20f)
            setPadding(20, 20, 20, 20)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 14 }
            setOnClickListener { onClick() }
        }
        val img = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(150, 150).apply { marginEnd = 20 }
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = roundBg(Color.parseColor("#2B2B2B"), 12f)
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
            setTextColor(TEXT_PRIMARY)
            typeface = Typeface.DEFAULT_BOLD
        })
        if (subtitle.isNotEmpty()) {
            col.addView(TextView(this).apply {
                text = subtitle
                textSize = 13f
                setTextColor(ACCENT)
            })
        }
        if (notes.isNotEmpty()) {
            col.addView(TextView(this).apply {
                text = notes
                textSize = 12f
                setTextColor(TEXT_SECONDARY)
            })
        }
        card.addView(img)
        card.addView(col)
        return card
    }

    private fun addDeleteButton(card: LinearLayout, onDelete: () -> Unit) {
        val del = Button(this).apply {
            text = "حذف"
            textSize = 12f
            setTextColor(Color.WHITE)
            background = roundBg(DANGER, 14f)
            setOnClickListener { onDelete() }
        }
        card.addView(del)
    }

    private fun addEmptyHint(msg: String) {
        mainContainer.addView(TextView(this).apply {
            text = msg
            setTextColor(TEXT_SECONDARY)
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

    private fun showFullImageDialog(title: String, path: String) {
        val iv = ImageView(this).apply {
            setImageBitmap(BitmapFactory.decodeFile(path))
            adjustViewBounds = true
        }
        AlertDialog.Builder(this)
            .setTitle(title)
            .setView(iv)
            .setPositiveButton("إغلاق", null)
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
