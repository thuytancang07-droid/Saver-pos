package com.example.util

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.example.data.model.Order
import com.example.data.model.StoreInfo
import java.io.File
import java.io.FileOutputStream
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Formatters {
    private val vndFormatter: DecimalFormat by lazy {
        val symbols = DecimalFormatSymbols(Locale("vi", "VN")).apply {
            groupingSeparator = '.'
        }
        DecimalFormat("#,###", symbols)
    }

    private val dateTimeFormatter by lazy {
        SimpleDateFormat("HH:mm dd/MM/yyyy", Locale("vi", "VN"))
    }

    private val dayKeyFormatter by lazy {
        SimpleDateFormat("dd/MM/yyyy", Locale("vi", "VN"))
    }

    fun formatVnd(amount: Long): String = "${vndFormatter.format(amount)} đ"

    fun formatDateTime(millis: Long): String = dateTimeFormatter.format(Date(millis))

    fun dayKey(millis: Long): String = dayKeyFormatter.format(Date(millis))

    fun normalizeVn(input: String): String {
        val decomposed = Normalizer.normalize(input.lowercase(Locale("vi", "VN")), Normalizer.Form.NFD)
        return decomposed
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .replace('đ', 'd')
            .trim()
    }

    fun extractVietnameseQuantity(rawText: String): Int {
        val digitMatch = Regex("\\b(\\d+)\\b").find(rawText)
        if (digitMatch != null) {
            return (digitMatch.groupValues[1].toIntOrNull() ?: 1).coerceAtLeast(1)
        }
        val norm = normalizeVn(rawText)
        val wordMap = mapOf(
            "mot" to 1, "hai" to 2, "ba" to 3, "bon" to 4, "tu" to 4,
            "nam" to 5, "sau" to 6, "bay" to 7, "tam" to 8, "chin" to 9, "muoi" to 10
        )
        for ((word, qty) in wordMap) {
            if (Regex("\\b$word\\b").containsMatchIn(norm)) {
                return qty
            }
        }
        return 1
    }

    fun buildInvoicePlainText(order: Order, storeInfo: StoreInfo): String {
        val lines = mutableListOf(
            "HÓA ĐƠN ${storeInfo.name.uppercase(Locale("vi", "VN"))}",
            "${storeInfo.address} | ĐT: ${storeInfo.phone}",
            "Mã đơn: ${order.id} • ${formatDateTime(order.createdAtMillis)}",
            "Khách hàng: ${order.customerName}" +
                if (order.customerPhone.isNotBlank()) " - ${order.customerPhone}" else "",
            "------------------------"
        )
        order.items.forEach { item ->
            lines.add("• ${item.name} x${item.qty}: ${formatVnd(item.price * item.qty)}")
        }
        lines.add("------------------------")
        if (order.discount > 0) lines.add("Giảm giá: -${formatVnd(order.discount)}")
        if (order.extraFee > 0) lines.add("Phụ phí / Công lắp: +${formatVnd(order.extraFee)}")
        lines.add("TỔNG CỘNG: ${formatVnd(order.total)}")
        lines.add("Đã trả: ${formatVnd(order.paid)}")
        if (order.debt > 0) lines.add("CÒN NỢ: ${formatVnd(order.debt)}")
        lines.add(storeInfo.footer)
        return lines.joinToString("\n")
    }
}

object InvoicePngHelper {
    fun renderInvoiceBitmap(order: Order, storeInfo: StoreInfo): Bitmap {
        val width = 800
        val height = 470 + order.items.size * 70 +
            (if (order.discount > 0) 38 else 0) +
            (if (order.extraFee > 0) 38 else 0) +
            (if (order.debt > 0) 42 else 0)

        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)

        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, width.toFloat(), 160f,
                Color.parseColor("#1E3A8A"),
                Color.parseColor("#2563EB"),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, width.toFloat(), 164f, headerPaint)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 34f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(storeInfo.name.uppercase(Locale("vi", "VN")), width / 2f, 56f, titlePaint)

        val subHeaderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#DBEAFE")
            textSize = 19f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("${storeInfo.address} • ĐT: ${storeInfo.phone}", width / 2f, 92f, subHeaderPaint)

        val codePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FDE047")
            textSize = 21f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("HÓA ĐƠN BÁN HÀNG • ${order.id}", width / 2f, 134f, codePaint)

        var y = 210f
        val leftTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1E293B")
            textSize = 20f
            textAlign = Paint.Align.LEFT
        }
        val customerLine = "Khách hàng: ${order.customerName}" +
            if (order.customerPhone.isNotBlank()) " (${order.customerPhone})" else ""
        canvas.drawText(customerLine, 42f, y, leftTextPaint)

        y += 32f
        val mutedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#64748B")
            textSize = 17f
            textAlign = Paint.Align.LEFT
        }
        canvas.drawText("Thời gian: ${Formatters.formatDateTime(order.createdAtMillis)}", 42f, y, mutedPaint)

        y += 24f
        val dashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CBD5E1")
            strokeWidth = 2f
            style = Paint.Style.STROKE
            pathEffect = DashPathEffect(floatArrayOf(8f, 8f), 0f)
        }
        canvas.drawLine(42f, y, width - 42f, y, dashPaint)

        y += 40f
        val itemTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 20f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.LEFT
        }
        val rightBoldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 20f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.RIGHT
        }

        order.items.forEach { item ->
            val title = if (item.name.length > 34) item.name.take(34) + "..." else item.name
            canvas.drawText("$title (x${item.qty})", 42f, y, itemTitlePaint)
            canvas.drawText(Formatters.formatVnd(item.price * item.qty), width - 42f, y, rightBoldPaint)
            y += 26f
            canvas.drawText("Đơn giá: ${Formatters.formatVnd(item.price)}", 42f, y, mutedPaint)
            y += 42f
        }

        canvas.drawLine(42f, y - 10f, width - 42f, y - 10f, dashPaint)
        y += 28f

        if (order.discount > 0) {
            val discPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#059669")
                textSize = 19f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            discPaint.textAlign = Paint.Align.LEFT
            canvas.drawText("Ưu đãi / Giảm giá:", 42f, y, discPaint)
            discPaint.textAlign = Paint.Align.RIGHT
            canvas.drawText("-${Formatters.formatVnd(order.discount)}", width - 42f, y, discPaint)
            y += 36f
        }

        if (order.extraFee > 0) {
            leftTextPaint.textAlign = Paint.Align.LEFT
            canvas.drawText("Phụ phí / Công lắp:", 42f, y, leftTextPaint)
            rightBoldPaint.textAlign = Paint.Align.RIGHT
            canvas.drawText("+${Formatters.formatVnd(order.extraFee)}", width - 42f, y, rightBoldPaint)
            y += 36f
        }

        val totalPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1D4ED8")
            textSize = 26f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        totalPaint.textAlign = Paint.Align.LEFT
        canvas.drawText("TỔNG THANH TOÁN:", 42f, y, totalPaint)
        totalPaint.textAlign = Paint.Align.RIGHT
        canvas.drawText(Formatters.formatVnd(order.total), width - 42f, y, totalPaint)
        y += 38f

        leftTextPaint.textAlign = Paint.Align.LEFT
        canvas.drawText("Khách đã thanh toán:", 42f, y, leftTextPaint)
        leftTextPaint.textAlign = Paint.Align.RIGHT
        canvas.drawText(Formatters.formatVnd(order.paid), width - 42f, y, leftTextPaint)
        y += 34f

        if (order.debt > 0) {
            val debtPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#DC2626")
                textSize = 21f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            debtPaint.textAlign = Paint.Align.LEFT
            canvas.drawText("CÒN NỢ LẠI:", 42f, y, debtPaint)
            debtPaint.textAlign = Paint.Align.RIGHT
            canvas.drawText(Formatters.formatVnd(order.debt), width - 42f, y, debtPaint)
        }

        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#64748B")
            textSize = 16f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.ITALIC)
            textAlign = Paint.Align.CENTER
        }
        val footerText = if (storeInfo.footer.length > 68) storeInfo.footer.take(65) + "..." else storeInfo.footer
        canvas.drawText(footerText, width / 2f, height - 28f, footerPaint)

        return bitmap
    }

    fun shareInvoicePng(context: Context, order: Order, storeInfo: StoreInfo) {
        val bitmap = renderInvoiceBitmap(order, storeInfo)
        val dir = File(context.cacheDir, "invoices").apply { mkdirs() }
        val file = File(dir, "HoaDon_${order.id}.png")
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        val uri: Uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, Formatters.buildInvoicePlainText(order, storeInfo))
            putExtra(Intent.EXTRA_SUBJECT, "Hóa đơn ${order.id} - ${storeInfo.name}")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Chia sẻ hóa đơn qua Zalo / Messenger"))
    }

    fun saveInvoicePngToGallery(context: Context, order: Order, storeInfo: StoreInfo): Boolean {
        return runCatching {
            val bitmap = renderInvoiceBitmap(order, storeInfo)
            val fileName = "HoaDon_${order.id}_${System.currentTimeMillis() % 10000}.png"
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/SAVERPos")
                }
            }
            val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: return false
            context.contentResolver.openOutputStream(uri)?.use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            true
        }.getOrDefault(false)
    }
}
