package com.vault.viewer

import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.davemorrissey.labs.subsamplingscaleimageview.ImageSource
import com.davemorrissey.labs.subsamplingscaleimageview.SubsamplingScaleImageView
import kotlinx.coroutines.*
import java.io.File
import java.io.FileOutputStream

class MainActivity : AppCompatActivity() {

    private lateinit var vaultDir: File
    private lateinit var listContainer: LinearLayout
    private lateinit var viewerContainer: FrameLayout
    private lateinit var imageView: SubsamplingScaleImageView
    private lateinit var listView: ListView
    private lateinit var statusText: TextView
    private lateinit var progressBar: ProgressBar
    private var filesList: List<File> = emptyList()

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    private val pickImage = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { importImage(it) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        vaultDir = File(filesDir, "vault").apply { mkdirs() }

        val root = FrameLayout(this)

        // --- واجهة القائمة ---
        listContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 48, 32, 32)
        }

        val importBtn = Button(this).apply {
            text = "استيراد صورة جديدة إلى الخزنة"
            setOnClickListener { pickImage.launch(arrayOf("image/*")) }
        }

        statusText = TextView(this).apply {
            text = "اضغط على الصورة لفتحها، أو اضغط مطولاً لحذفها"
            setPadding(0, 16, 0, 16)
        }

        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            visibility = View.GONE
            isIndeterminate = true
        }

        listView = ListView(this)

        listContainer.addView(importBtn)
        listContainer.addView(statusText)
        listContainer.addView(progressBar)
        listContainer.addView(listView)

        // --- واجهة العارض بالتقطيع المتدرج ---
        viewerContainer = FrameLayout(this).apply {
            visibility = View.GONE
            setBackgroundColor(0xFF000000.toInt())
        }

        imageView = SubsamplingScaleImageView(this).apply {
            maxScale = 25f
            setMinimumDpi(10)
        }

        val closeBtn = Button(this).apply {
            text = "رجوع"
            setOnClickListener { closeViewer() }
        }
        val closeParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.START
        ).apply { setMargins(24, 48, 24, 24) }

        viewerContainer.addView(imageView)
        viewerContainer.addView(closeBtn, closeParams)

        root.addView(listContainer)
        root.addView(viewerContainer)
        setContentView(root)

        listView.setOnItemClickListener { _, _, position, _ ->
            openViewer(filesList[position])
        }

        listView.setOnItemLongClickListener { _, _, position, _ ->
            confirmDelete(filesList[position])
            true
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (viewerContainer.visibility == View.VISIBLE) {
                    closeViewer()
                } else {
                    finish()
                }
            }
        })

        refreshList()
    }

    private fun importImage(uri: Uri) {
        progressBar.visibility = View.VISIBLE
        statusText.text = "جاري نسخ الصورة تدريجياً دون استهلاك الذاكرة..."

        scope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    val fileName = getFileName(uri) ?: "img_${System.currentTimeMillis()}.jpg"
                    val destFile = File(vaultDir, fileName)
                    contentResolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(destFile).use { output ->
                            val buffer = ByteArray(64 * 1024) // 64KB في كل دفعة
                            var bytesRead: Int
                            while (input.read(buffer).also { bytesRead = it } != -1) {
                                output.write(buffer, 0, bytesRead)
                            }
                        }
                    }
                    true
                } catch (e: Exception) {
                    false
                }
            }

            progressBar.visibility = View.GONE
            if (result) {
                statusText.text = "تم حفظ الصورة في الخزنة! يمكنك الآن حذفها من الاستوديو."
                refreshList()
            } else {
                statusText.text = "حدث خطأ أثناء النسخ. تأكد من توفر مساحة كافية."
            }
        }
    }

    private fun getFileName(uri: Uri): String? {
        var name: String? = null
        contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (cursor.moveToFirst() && index >= 0) {
                name = cursor.getString(index)
            }
        }
        return name
    }

    private fun refreshList() {
        filesList = vaultDir.listFiles()?.sortedByDescending { it.lastModified() } ?: emptyList()
        val displayNames = filesList.map { file ->
            val sizeMb = String.format("%.1f", file.length() / (1024.0 * 1024.0))
            "${file.name}  ($sizeMb MB)"
        }
        listView.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, displayNames)
    }

    private fun openViewer(file: File) {
        listContainer.visibility = View.GONE
        viewerContainer.visibility = View.VISIBLE
        imageView.setImage(ImageSource.uri(Uri.fromFile(file)))
    }

    private fun closeViewer() {
        imageView.recycle()
        viewerContainer.visibility = View.GONE
        listContainer.visibility = View.VISIBLE
    }

    private fun confirmDelete(file: File) {
        AlertDialog.Builder(this)
            .setTitle("حذف الصورة")
            .setMessage("هل تريد حذف ${file.name} نهائياً من التطبيق؟")
            .setPositiveButton("حذف") { _, _ ->
                file.delete()
                refreshList()
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
        imageView.recycle()
    }
}
