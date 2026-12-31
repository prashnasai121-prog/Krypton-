package app.krypton
import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.*
import android.os.Bundle
import android.util.Base64
import android.view.*
import android.view.accessibility.*
import android.widget.*
import java.io.ByteArrayOutputStream
import kotlin.coroutines.*

class Control : AccessibilityService() {
  companion object { var me: Control? = null }
  private val nodes = mutableListOf<AccessibilityNodeInfo>()
  override fun onServiceConnected() { me = this }
  override fun onDestroy() { me = null; super.onDestroy() }
  override fun onAccessibilityEvent(e: AccessibilityEvent?) {}
  override fun onInterrupt() {}

  fun read(): String {
    nodes.clear()
    val out = StringBuilder("app=${rootInActiveWindow?.packageName}\n")
    fun walk(n: AccessibilityNodeInfo?) {
      if (n == null || nodes.size >= 150) return
      val label = if (n.isPassword) "password field" else (n.text ?: n.contentDescription)?.toString().orEmpty()
      if (n.isVisibleToUser && (label.isNotEmpty() || n.isClickable || n.isEditable || n.isScrollable)) {
        out.append("${nodes.size}: ${label.take(80)}${if (n.isClickable) " [tap]" else ""}${if (n.isEditable) " [edit]" else ""}${if (n.isScrollable) " [scroll]" else ""}\n")
        nodes.add(n)
      }
      for (i in 0 until n.childCount) walk(n.getChild(i))
    }
    walk(rootInActiveWindow)
    return out.toString()
  }
  fun label(i: Int): String {
    val n = nodes.getOrNull(i) ?: return ""
    val kids = (0 until n.childCount).mapNotNull { n.getChild(it) }.joinToString(" ") { "${it.text ?: it.contentDescription ?: ""}" }
    return "${n.text ?: ""} ${n.contentDescription ?: ""} $kids"
  }
  fun tap(i: Int): Boolean {
    var n = nodes.getOrNull(i)
    while (n != null && !n.isClickable) n = n.parent
    return n?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
  }
  fun scroll(i: Int, down: Boolean) = nodes.getOrNull(i)?.performAction(
    if (down) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) == true
  fun type(i: Int, text: String, enter: Boolean): Boolean {
    val n = nodes.getOrNull(i) ?: return false
    if (n.isPassword) return false
    val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) }
    val ok = n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    return if (ok && enter) n.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id) else ok
  }
  fun open(name: String): Boolean {
    val apps = packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
    val hit = apps.firstOrNull { it.loadLabel(packageManager).toString().equals(name, true) }
      ?: apps.firstOrNull { it.loadLabel(packageManager).contains(name, true) } ?: return false
    startActivity(packageManager.getLaunchIntentForPackage(hit.activityInfo.packageName)!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    return true
  }
  suspend fun shot(): String? = suspendCoroutine { c ->
    takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
      override fun onSuccess(s: ScreenshotResult) {
        val bmp = Bitmap.wrapHardwareBuffer(s.hardwareBuffer, s.colorSpace)!!.copy(Bitmap.Config.ARGB_8888, false)
        s.hardwareBuffer.close()
        val out = ByteArrayOutputStream()
        Bitmap.createScaledBitmap(bmp, 720, bmp.height * 720 / bmp.width, true).compress(Bitmap.CompressFormat.JPEG, 65, out)
        c.resume(Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP))
      }
      override fun onFailure(code: Int) = c.resume(null)
    })
  }
  // Allow/Deny bar drawn over whatever app is open
  suspend fun ask(question: String): Boolean = suspendCoroutine { c ->
    val wm = getSystemService(WindowManager::class.java)
    val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.rgb(6, 18, 38)); setPadding(30, 30, 30, 30) }
    box.addView(TextView(this).apply { text = question; setTextColor(Color.CYAN) })
    for (ok in listOf(true, false)) box.addView(Button(this).apply {
      text = if (ok) "Allow" else "Deny"
      setOnClickListener { wm.removeView(box); c.resume(ok) }
    })
    wm.addView(box, WindowManager.LayoutParams(-1, -2, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
      WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT).apply { gravity = Gravity.BOTTOM })
  }
}
