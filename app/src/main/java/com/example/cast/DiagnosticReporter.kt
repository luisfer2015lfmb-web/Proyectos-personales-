package com.example.cast

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import java.io.File
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object DiagnosticReporter {
    private const val GITHUB_ISSUES_URL = "https://github.com/luisfer2015lfmb-web/MirraCast/issues/new"
    private const val MAX_SAVED_REPORTS = 20
    private val recentLogs = ArrayDeque<String>(25)

    fun logEvent(message: String) {
        val safeMsg = message.replace(Regex("(?i)pin[=:\\s]+\\d+"), "pin=****")
        synchronized(recentLogs) {
            if (recentLogs.size >= 25) recentLogs.removeFirst()
            recentLogs.addLast("[${System.currentTimeMillis() % 100000}] $safeMsg")
        }
    }

    fun buildReport(appVersion: String, role: String, targetInfo: String, lastError: String): String {
        val logsText = synchronized(recentLogs) {
            if (recentLogs.isEmpty()) "Sin eventos" else recentLogs.joinToString("\n")
        }
        return buildString {
            appendLine("=== Reporte MirraCast ===")
            appendLine("App: v$appVersion")
            appendLine("Dispositivo: ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("Rol: $role")
            appendLine("Destino/Puerto: $targetInfo")
            appendLine("Error: $lastError")
            appendLine()
            appendLine("--- Últimos eventos ---")
            append(logsText)
        }
    }

    fun saveReportLocally(context: Context, report: String): File {
        val dir = File(context.filesDir, "diagnostics").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val file = File(dir, "mirracast_diag_$stamp.txt")
        file.writeText(report)
        pruneOldReports(dir)
        return file
    }

    fun listSavedReports(context: Context): List<File> {
        val dir = File(context.filesDir, "diagnostics")
        if (!dir.exists()) return emptyList()
        return dir.listFiles { f -> f.isFile && f.extension == "txt" }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()
    }

    private fun pruneOldReports(dir: File) {
        val files = dir.listFiles { f -> f.isFile && f.extension == "txt" }
            ?.sortedByDescending { it.lastModified() }
            ?: return
        files.drop(MAX_SAVED_REPORTS).forEach { it.delete() }
    }

    fun captureAndSave(
        context: Context,
        appVersion: String,
        role: String,
        targetInfo: String,
        lastError: String,
    ): Pair<String, File> {
        val report = buildReport(appVersion, role, targetInfo, lastError)
        val file = saveReportLocally(context, report)
        return report to file
    }

    fun copyToClipboard(context: Context, report: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Reporte MirraCast", report))
        Toast.makeText(context, "Reporte copiado y guardado.", Toast.LENGTH_SHORT).show()
    }

    fun openGitHubIssue(context: Context, rawTitle: String, report: String) {
        val prefixedTitle = if (rawTitle.startsWith("[MirraCast]")) rawTitle else "[MirraCast] $rawTitle"
        val encodedTitle = URLEncoder.encode(prefixedTitle, "UTF-8")
        val encodedBody = URLEncoder.encode(report.take(3500), "UTF-8")
        val url = "$GITHUB_ISSUES_URL?title=$encodedTitle&body=$encodedBody"
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(context, "No se encontró un navegador para abrir GitHub.", Toast.LENGTH_SHORT).show()
        }
    }
}
