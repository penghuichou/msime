package io.github.penghuichou.msime.lite.contacts

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import org.json.JSONArray

/**
 * 严格最小化通讯录姓名读取器：
 * - 仅访问 ContactsContract.Contacts.CONTENT_URI 的 DISPLAY_NAME_PRIMARY 一列
 * - 绝不查询电话号码、电子邮箱、地址、备注等任何联系方式表
 * - 仅提取 2..6 字纯中文姓名供本地离线建拼音索引
 */
object ContactsNameReader {

    private const val MAX_NAMES = 1000

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) ==
            PackageManager.PERMISSION_GRANTED

    fun readChineseNames(context: Context): List<String> {
        if (!hasPermission(context)) return emptyList()
        val seen = LinkedHashSet<String>()
        val projection = arrayOf(ContactsContract.Contacts.DISPLAY_NAME_PRIMARY)
        runCatching {
            context.contentResolver.query(
                ContactsContract.Contacts.CONTENT_URI,
                projection,
                null,
                null,
                null,
            )?.use { cursor ->
                val nameCol = cursor.getColumnIndex(ContactsContract.Contacts.DISPLAY_NAME_PRIMARY)
                if (nameCol < 0) return emptyList()
                while (cursor.moveToNext() && seen.size < MAX_NAMES) {
                    val raw = cursor.getString(nameCol)?.trim().orEmpty()
                    if (isValidChineseName(raw)) {
                        seen.add(raw)
                    }
                }
            }
        }
        return seen.toList()
    }

    fun readChineseNamesJson(context: Context): Pair<Int, String> {
        val list = readChineseNames(context)
        val arr = JSONArray()
        for (name in list) {
            arr.put(name)
        }
        return list.size to arr.toString()
    }

    private fun isValidChineseName(text: String): Boolean {
        if (text.length !in 2..6) return false
        return text.all { c ->
            val code = c.code
            (code in 0x4E00..0x9FFF) || (code in 0x3400..0x4DBF) || (code in 0xF900..0xFAFF)
        }
    }
}
