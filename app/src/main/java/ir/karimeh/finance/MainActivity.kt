package ir.karimeh.finance

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max

private const val PREFS = "karimeh_finance"
private const val DATA_KEY = "karimeh_v2_data"
private const val GREEN = 0xFF145A42.toInt()
private const val GOLD = 0xFFC6A04A.toInt()
private const val CREAM = 0xFFF7F4EA.toInt()
private const val INK = 0xFF26332B.toInt()

private data class Capital(val id: Long, val amount: Long, val date: String, val note: String)
private data class Supplier(val id: Long, val name: String, val mobile: String = "", val cardNumber: String = "")
private data class StockAdjustment(
    val id: Long, val productId: Long, val quantity: Double, val date: String,
    val note: String, val cashReceived: Long = 0L, val costPrice: Long = 0L
)
private data class Product(val id: Long, val name: String, val unit: String)
private data class Purchase(
    val id: Long, val supplierId: Long, val supplierName: String,
    val productId: Long, val productName: String, val qty: Double,
    val purchasePrice: Long, val salePrice: Long, val cashPaid: Long, val date: String, val invoiceId: Long = 0L
) { val total: Long get() = (qty * purchasePrice).toLong(); val debt: Long get() = total - cashPaid }
private data class SupplierPayment(val id: Long, val supplierId: Long, val amount: Long, val date: String, val note: String)
// اصلاح دستی مانده بدهی؛ مبلغ مثبت بدهی را زیاد و مبلغ منفی آن را کم می‌کند.
private data class SupplierBalanceAdjustment(val id: Long, val supplierId: Long, val amount: Long, val date: String, val note: String)
private data class CreditSale(
    val id: Long, val customer: String, val productId: Long, val productName: String,
    val qty: Double, val salePrice: Long, val paidAtSale: Long, val date: String,
    val note: String = "", val costPrice: Long = 0L
) { val total: Long get() = (qty * salePrice).toLong(); val debt: Long get() = total - paidAtSale }
private data class CustomerPayment(val id: Long, val saleId: Long, val amount: Long, val date: String, val note: String)
private data class OtherExpense(val id: Long, val title: String, val amount: Long, val date: String, val note: String)
private data class NeedItem(
    val id: Long, val name: String, val quantity: Double, val unit: String,
    val note: String, val priority: String, val sourceProductId: Long = 0L,
    val done: Boolean = false
)

class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences(PREFS, MODE_PRIVATE) }
    private val capitals = mutableListOf<Capital>()
    private val suppliers = mutableListOf<Supplier>()
    private val products = mutableListOf<Product>()
    private val purchases = mutableListOf<Purchase>()
    private val supplierPayments = mutableListOf<SupplierPayment>()
    private val supplierBalanceAdjustments = mutableListOf<SupplierBalanceAdjustment>()
    private val creditSales = mutableListOf<CreditSale>()
    private val customerPayments = mutableListOf<CustomerPayment>()
    private val stockAdjustments = mutableListOf<StockAdjustment>()
    private val otherExpenses = mutableListOf<OtherExpense>()
    private val needItems = mutableListOf<NeedItem>()
    // نام‌هایی که کاربر تایپ کرده، حتی اگر هنوز خرید یا کالای موجودی نداشته باشند.
    private val productNameDrafts = mutableListOf<String>()
    private lateinit var root: LinearLayout
    private lateinit var content: LinearLayout
    private lateinit var nav: LinearLayout
    private var page = "home"
    private val createPdfRequest = 8821
    private var pendingPdfText = ""
    private var keepFormOpen = false
    private var supplierGridView = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = GREEN
        window.navigationBarColor = GREEN
        window.decorView.layoutDirection = View.LAYOUT_DIRECTION_RTL
        loadData()
        buildShell()
        showPage("home")
        KarimehBackup.schedule(this)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == createPdfRequest && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            try {
                contentResolver.openOutputStream(uri)?.use { writePdf(it, pendingPdfText) }
                toast("گزارش PDF ذخیره شد")
            } catch (e: Exception) { toast("ذخیره PDF انجام نشد: ${e.message}") }
        }
        if (requestCode == 7412 && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            val flags = (data.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) or (data.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            try {
                contentResolver.takePersistableUriPermission(uri, flags)
                prefs.edit().putString(KarimehBackup.PREF_TREE_URI, uri.toString()).apply()
                KarimehBackup.schedule(this)
                toast("پوشه پشتیبان انتخاب شد؛ پشتیبان‌گیری ماهانه فعال است")
            } catch (e: Exception) { toast("ذخیره دسترسی پوشه انجام نشد: ${e.message}") }
        }
        if (requestCode == 7414 && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            restoreBackupFromUri(uri)
        }
    }

    private fun buildShell() {
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(CREAM); layoutDirection = View.LAYOUT_DIRECTION_RTL }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(17), dp(20), dp(16))
            background = GradientDrawable(GradientDrawable.Orientation.RIGHT_LEFT, intArrayOf(GREEN, 0xFF0C3829.toInt()))
        }
        header.addView(text("دفتر مالی کریمه", 23, Color.WHITE, true))
        header.addView(text("حسابداری فروشگاه مواد غذایی", 14, 0xFFE7EDE8.toInt()))
        header.addView(text("امروز: ${today()}", 16, Color.WHITE, true))
        root.addView(header, LinearLayout.LayoutParams(-1, -2))
        val scroll = ScrollView(this).apply { isFillViewport = true }
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(15), dp(13), dp(15), dp(20)); layoutDirection = View.LAYOUT_DIRECTION_RTL }
        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        nav = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; setPadding(dp(3), dp(5), dp(3), dp(5)); setBackgroundColor(Color.WHITE) }
        root.addView(nav, LinearLayout.LayoutParams(-1, dp(62)))
        setContentView(root)
        buildNav()
    }

    private fun buildNav() {
        nav.removeAllViews()
        val items = listOf("home" to "خانه", "purchase" to "خرید", "sales" to "فروش", "more" to "بیشتر")
        items.forEach { (key, title) ->
            val selected = page == key || (key == "more" && page in listOf("suppliers", "credit", "reports", "inventory", "expenses", "needs"))
            val b = TextView(this).apply {
                text = title; gravity = Gravity.CENTER; textSize = 13f
                setTextColor(if (selected) Color.WHITE else GREEN)
                typeface = Typeface.create("sans-serif", Typeface.BOLD)
                setPadding(dp(5), dp(9), dp(5), dp(9))
                background = rounded(if (selected) GREEN else 0xFFF7F4EA.toInt(), 12, if (selected) GOLD else 0xFFE4DFD3.toInt())
                setOnClickListener {
                    if (key == "more") showMoreMenu() else showPage(key)
                }
            }
            val lp = LinearLayout.LayoutParams(0, dp(48), 1f).apply { setMargins(dp(3), dp(2), dp(3), dp(2)) }
            nav.addView(b, lp)
        }
    }

    private fun showMoreMenu() {
        val labels = arrayOf("لیست اقلام موردنیاز فروشگاه", "ثبت آورده / پول نقد فروشگاه", "حساب تأمین‌کنندگان", "طلب از مشتریان", "سایر هزینه‌ها", "گزارش‌ها")
        AlertDialog.Builder(this).setTitle("بخش‌های برنامه").setItems(labels) { _, which ->
            when (which) {
                0 -> showPage("needs")
                1 -> capitalDialog()
                2 -> showPage("suppliers")
                3 -> showPage("credit")
                4 -> showPage("expenses")
                5 -> showPage("reports")
            }
        }.show()
    }

    private fun showPage(which: String) {
        syncAutomaticNeedItems()
        page = which; buildNav(); content.removeAllViews()
        when (which) {
            "home" -> homePage()
            "purchase" -> purchasePage()
            "suppliers" -> suppliersPage()
            "inventory" -> inventoryPage()
            "credit" -> creditPage()
            "reports" -> reportsPage()
            "expenses" -> expensesPage()
            "needs" -> needsPage()
            "sales" -> salesPage()
        }
    }

    private fun homePage() {
        section("خلاصه وضعیت مالی")
        val metrics = listOf(
            Triple("کل آورده ثبت‌شده", moneyWithWords(capitals.sumOf { it.amount }), "سرمایه واردشده به فروشگاه"),
            Triple("موجودی پول نقد", moneyWithWords(cashBalance()), "پول در دسترس فروشگاه"),
            Triple("بدهی تأمین‌کنندگان", moneyWithWords(totalSupplierDebt()), "مانده خریدهای تسویه‌نشده"),
            Triple("طلب از مشتریان", moneyWithWords(totalReceivable()), "مانده فروش‌های نسیه")
        )
        val grid = GridLayout(this).apply { columnCount = 2; rowCount = 2; useDefaultMargins = false; alignmentMode = GridLayout.ALIGN_MARGINS }
        metrics.forEachIndexed { index, metric ->
            val params = GridLayout.LayoutParams(GridLayout.spec(index / 2), GridLayout.spec(index % 2, 1f)).apply {
                width = 0; height = -2; setMargins(dp(4), dp(4), dp(4), dp(4))
            }
            grid.addView(homeMetricCard(metric.first, metric.second, metric.third), params)
        }
        content.addView(grid, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
        smallNote("تعداد کالاها: ${products.size} قلم  |  مجموع موجودی: ${qty(products.sumOf { stockOf(it.id) })} واحد\nتمام مبالغ به تومان هستند.")
        section("جستجوی کالا")
        val search = input("نام کامل یا بخشی از نام کالا")
        content.addView(search)
        val results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(results)
        fun refreshProductResults() {
            results.removeAllViews()
            val query = normalizeSearch(search.text.toString())
            val matches = products.filter { query.isBlank() || normalizeSearch(it.name).contains(query) }
            if (matches.isEmpty()) {
                results.addView(text(if (query.isBlank()) "هنوز کالایی ثبت نشده است." else "کالایی با این نام پیدا نشد.", 16, 0xFF7B817C.toInt()))
                return
            }
            matches.forEach { p -> results.addView(homeProductCard(p)) }
        }
        search.addTextChangedListener(simpleWatcher { refreshProductResults() })
        refreshProductResults()
    }

    private fun homeProductCard(p: Product): LinearLayout {
        val last = purchases.filter { it.productId == p.id }.maxByOrNull { it.id }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(11), dp(14), dp(10))
            background = rounded(Color.WHITE, 15, 0xFFE8E2D6.toInt())
        }
        box.addView(text(p.name, 18, GREEN, true))
        box.addView(text("موجودی فعلی: ${qty(stockOf(p.id))} ${p.unit}", 17, INK, true))
        box.addView(text(
            if (last == null) "قیمت خرید و فروش هنوز ثبت نشده است"
            else "آخرین خرید: ${moneyDigits(last.purchasePrice)} تومان | قیمت فروش: ${moneyDigits(last.salePrice)} تومان",
            14, 0xFF606960.toInt()
        ))
        val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun productButton(label: String, click: () -> Unit) {
            val b = TextView(this).apply {
                text = label; gravity = Gravity.CENTER; textSize = 14f
                typeface = Typeface.DEFAULT_BOLD; setTextColor(GREEN)
                setPadding(dp(8), dp(9), dp(8), dp(9))
                background = rounded(CREAM, 9, GOLD)
                setOnClickListener { click() }
            }
            buttons.addView(b, LinearLayout.LayoutParams(0, -2, 1f).apply {
                setMargins(dp(3), dp(6), dp(3), 0)
            })
        }
        productButton("کاهش موجودی") { stockAdjustmentDialog(p.id) }
        productButton("حذف کالا") { deleteProduct(p) }
        box.addView(buttons)
        return box.apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
        }
    }

    private fun homeMetricCard(title: String, value: String, detail: String): LinearLayout {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(9), dp(12), dp(9), dp(12))
            minimumHeight = dp(126)
            background = rounded(Color.WHITE, 15, 0xFFE8E2D6.toInt())
        }
        box.addView(text(title, 16, 0xFF6F786F.toInt(), true).apply { gravity = Gravity.CENTER })
        box.addView(text(value, 17, GREEN, true).apply { gravity = Gravity.CENTER; setPadding(0, dp(5), 0, dp(4)) })
        box.addView(text(detail, 13, 0xFF606960.toInt()).apply { gravity = Gravity.CENTER })
        return box
    }

    private fun purchasePage() {
        section("ثبت خرید کالا")
        smallNote("هر خرید سابقه قیمت مستقل دارد. پرداخت نقدی از نقدینگی کم می‌شود و باقی مبلغ به بدهی همان تأمین‌کننده اضافه می‌شود.")
        action("＋ ثبت خرید جدید") { purchaseDialog() }
        section("آخرین خریدها")
        if (purchases.isEmpty()) empty("هنوز خریدی ثبت نشده است.")
        purchases.groupBy { it.invoiceId }.values.sortedByDescending { group -> group.maxOf { it.id } }.take(30).forEach { invoice ->
            val first = invoice.first()
            val total = invoice.sumOf { it.total }
            val paid = invoice.sumOf { it.cashPaid }
            val items = invoice.joinToString("\n") { "${it.productName}: ${qty(it.qty)} ${unitOf(it.productId)} × ${money(it.purchasePrice)} تومان" }
            val invoiceCard = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(15), dp(12), dp(15), dp(12)); background = rounded(Color.WHITE, 17, 0xFFE8E2D6.toInt()) }
            invoiceCard.addView(text("فاکتور خرید • ${first.supplierName}", 18, 0xFF6F786F.toInt(), true))
            invoiceCard.addView(text("جمع کل: ${money(total)} تومان", 22, GREEN, true))
            invoiceCard.addView(text("تاریخ: ${first.date}\nاقلام: ${invoice.size}\n$items\nپرداخت نقدی: ${money(paid)} تومان\nبدهی فاکتور: ${money(total - paid)} تومان", 16, 0xFF606960.toInt()))
            val editButton = TextView(this).apply {
                text = "✎ ویرایش فاکتور خرید"; gravity = Gravity.CENTER; textSize = 16f; typeface = Typeface.DEFAULT_BOLD
                setTextColor(GREEN); setPadding(dp(12), dp(12), dp(12), dp(8))
                setOnClickListener { purchaseDialog(first.invoiceId) }
            }
            invoiceCard.addView(editButton)
            content.addView(invoiceCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(9) })
        }
    }

    private fun suppliersPage() {
        section("حساب تأمین‌کنندگان")
        action("＋ افزودن تأمین‌کننده جدید") { supplierDialog() }
        action("＋ ثبت پرداخت / تسویه بدهی") { supplierPaymentDialog() }
        val switchRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; setPadding(0, dp(4), 0, dp(8)) }
        fun viewChoice(label: String, grid: Boolean) {
            val b = TextView(this).apply {
                text = label; gravity = Gravity.CENTER; textSize = 15f; typeface = Typeface.DEFAULT_BOLD
                setTextColor(if (supplierGridView == grid) Color.WHITE else GREEN)
                background = rounded(if (supplierGridView == grid) GREEN else Color.WHITE, 10, GOLD)
                setPadding(dp(16), dp(10), dp(16), dp(10))
                setOnClickListener { supplierGridView = grid; showPage("suppliers") }
            }
            switchRow.addView(b, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(4), 0, dp(4), 0) })
        }
        viewChoice("▦ چهارخانه‌ای", true); viewChoice("☰ فهرستی", false)
        content.addView(switchRow)
        section("فهرست تأمین‌کنندگان (${suppliers.size})")
        if (suppliers.isEmpty()) empty("هنوز تأمین‌کننده‌ای ثبت نشده است. از گزینه افزودن تأمین‌کننده جدید شروع کن.")
        if (supplierGridView) {
            suppliers.chunked(2).forEach { pair ->
                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.TOP }
                pair.forEach { supplier ->
                    val tile = supplierTile(supplier, true)
                    row.addView(tile, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(3), dp(3), dp(3), dp(7)) })
                }
                if (pair.size == 1) row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
                content.addView(row)
            }
        } else {
            suppliers.forEach { supplier -> content.addView(supplierTile(supplier, false), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }) }
        }
        section("پرداخت‌های ثبت‌شده")
        if (supplierPayments.isEmpty()) empty("پرداختی ثبت نشده است.")
        supplierPayments.sortedByDescending { it.id }.take(20).forEach { pay ->
            val name = suppliers.firstOrNull { it.id == pay.supplierId }?.name ?: "تأمین‌کننده حذف‌شده"
            card(name, "${money(pay.amount)} تومان", "${pay.date} ${pay.note}")
        }
        section("سوابق اصلاح مانده بدهی")
        if (supplierBalanceAdjustments.isEmpty()) empty("اصلاح مانده بدهی ثبت نشده است.")
        supplierBalanceAdjustments.sortedByDescending { it.id }.take(20).forEach { adjustment ->
            val name = suppliers.firstOrNull { it.id == adjustment.supplierId }?.name ?: "تأمین‌کننده حذف‌شده"
            val kind = if (adjustment.amount > 0L) "افزایش بدهی" else "کاهش بدهی"
            card(name, "$kind: ${moneyDigits(kotlin.math.abs(adjustment.amount))} تومان", "${adjustment.date} | ${adjustment.note}")
        }
    }

    private fun supplierTile(s: Supplier, compact: Boolean): LinearLayout {
        val balance = supplierBalance(s.id)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(if (compact) 10 else 15), dp(10), dp(if (compact) 10 else 15), dp(10))
            background = rounded(Color.WHITE, 15, 0xFFE4DFD3.toInt())
        }
        box.addView(text(s.name, if (compact) 17 else 19, GREEN, true))
        box.addView(text("مانده بدهی: ${moneyDigits(balance)} تومان", if (compact) 15 else 17, INK, true))
        if (!compact) box.addView(text("موبایل: ${s.mobile.ifBlank { "ثبت نشده" }}\nشماره کارت: ${s.cardNumber.ifBlank { "ثبت نشده" }}", 15, 0xFF606960.toInt()))
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        fun small(label: String, click: () -> Unit) {
            val b = TextView(this).apply { text = label; gravity = Gravity.CENTER; textSize = if (compact) 13f else 14f; setTextColor(GREEN); setPadding(dp(5), dp(9), dp(5), dp(9)); background = rounded(CREAM, 8, 0xFFE4DFD3.toInt()); setOnClickListener { click() } }
            actions.addView(b, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(2), dp(5), dp(2), 0) })
        }
        small("ویرایش") { supplierDialog(s) }
        small(if (compact) "اصلاح بدهی" else "ویرایش مانده بدهی") { editSupplierBalanceDialog(s) }
        small("حذف") { deleteSupplier(s) }
        small("تسویه کامل") { settleSupplierInOneTap(s) }
        box.addView(actions)
        return box
    }

    private fun supplierDialog(existing: Supplier? = null, afterSave: ((Supplier) -> Unit)? = null) {
        val box = formBox()
        val name = input("نام تأمین‌کننده").apply { setText(existing?.name.orEmpty()) }
        val mobile = input("شماره موبایل", number = true).apply { setText(existing?.mobile.orEmpty()) }
        val cardNo = input("شماره کارت", number = true).apply { setText(existing?.cardNumber.orEmpty()) }
        box.addView(name); box.addView(mobile); box.addView(cardNo)
        showForm(if (existing == null) "افزودن تأمین‌کننده" else "ویرایش تأمین‌کننده", box) {
            val n = name.text.toString().trim()
            if (n.isBlank()) return@showForm invalid("نام تأمین‌کننده را وارد کن")
            if (suppliers.any { it.id != existing?.id && it.name.equals(n, true) }) return@showForm invalid("این تأمین‌کننده قبلاً ثبت شده است")
            val saved = if (existing == null) Supplier(id(), n, mobile.text.toString().trim(), cardNo.text.toString().trim())
                else existing.copy(name = n, mobile = mobile.text.toString().trim(), cardNumber = cardNo.text.toString().trim())
            if (existing == null) suppliers.add(saved) else suppliers[suppliers.indexOfFirst { it.id == existing.id }] = saved
            saveData()
            if (afterSave != null) afterSave(saved) else showPage("suppliers")
            toast(if (existing == null) "تأمین‌کننده اضافه شد" else "اطلاعات تأمین‌کننده ویرایش شد")
        }
    }

    private fun editSupplierBalanceDialog(s: Supplier) {
        val current = supplierBalance(s.id)
        val box = formBox()
        val currentLabel = text("مانده فعلی: ${moneyDigits(current)} تومان", 17, GREEN, true)
        val amount = input("مانده بدهی صحیح به تومان", number = true).apply { setText(current.toString()) }
        val date = input("تاریخ اصلاح (شمسی)").apply { setText(today()) }
        val note = input("علت اصلاح مانده بدهی")
        box.addView(currentLabel); box.addView(amount); box.addView(date); box.addView(note)
        showForm("ویرایش مانده بدهی ${s.name}", box) {
            val target = parseMoney(amount.text.toString())
            if (target < 0L) return@showForm invalid("مانده بدهی نمی‌تواند منفی باشد")
            val difference = target - current
            if (difference == 0L) return@showForm invalid("مانده جدید با مانده فعلی برابر است؛ تغییری ثبت نشد")
            val reason = note.text.toString().trim().ifBlank { "اصلاح دستی مانده بدهی" }
            supplierBalanceAdjustments.add(
                SupplierBalanceAdjustment(id(), s.id, difference, date.text.toString().trim(), reason)
            )
            saveData(); showPage("suppliers")
            toast("مانده بدهی ${s.name} از ${money(current)} به ${money(target)} تومان اصلاح شد")
        }
    }

    private fun deleteSupplier(s: Supplier) {
        val hasHistory = purchases.any { it.supplierId == s.id } || supplierPayments.any { it.supplierId == s.id }
        if (hasHistory) return toast("این تأمین‌کننده سابقه خرید یا پرداخت دارد؛ برای حفظ سوابق مالی امکان حذف آن نیست. می‌توانی اطلاعاتش را ویرایش کنی.")
        AlertDialog.Builder(this).setTitle("حذف تأمین‌کننده")
            .setMessage("آیا تأمین‌کننده «${s.name}» حذف شود؟")
            .setNegativeButton("انصراف", null)
            .setPositiveButton("حذف") { _, _ -> suppliers.removeAll { it.id == s.id }; saveData(); showPage("suppliers"); toast("تأمین‌کننده حذف شد") }.show()
    }

    private fun inventoryPage() {
        section("موجودی و قیمت کالاها")
        action("＋ افزودن کالا") { productDialog() }
        if (products.isEmpty()) empty("با ثبت اولین خرید، کالا به فهرست اضافه می‌شود.")
        products.forEach { p ->
            val stock = stockOf(p.id)
            val last = purchases.filter { it.productId == p.id }.maxByOrNull { it.id }
            val averageCost = weightedAverageCost(p.id)
            card(p.name, "موجودی: ${qty(stock)} ${p.unit}", if (last == null) "هنوز خریدی ثبت نشده" else "میانگین خرید: ${money(averageCost)} | آخرین قیمت فروش: ${money(last.salePrice)} تومان")
            action("حذف کالا ${p.name}") { deleteProduct(p) }
            val history = purchases.filter { it.productId == p.id }.sortedByDescending { it.id }
            if (history.isNotEmpty()) {
                val historyText = history.take(8).joinToString("\n") { "${it.date}: خرید ${money(it.purchasePrice)} / فروش ${money(it.salePrice)} تومان" }
                smallNote("سابقه قیمت ${p.name}:\n$historyText")
            }
        }
        section("سوابق کاهش موجودی")
        val movements = stockAdjustments.sortedByDescending { it.id }
        if (movements.isEmpty()) empty("هنوز موردی برای کاهش موجودی ثبت نشده است.")
        movements.forEach { movement ->
            val product = products.firstOrNull { it.id == movement.productId }
            val kind = when { movement.cashReceived > 0L -> "فروش نقدی"; movement.note.startsWith("ضایعات:") -> "ضایعات"; else -> "کاهش عادی موجودی" }
            card(product?.name ?: "کالای حذف‌شده", "${qty(movement.quantity)} ${product?.unit ?: "واحد"} • $kind", "${movement.date}\nتوضیح: ${movement.note.ifBlank { "بدون توضیح" }}")
        }
        creditSales.sortedByDescending { it.id }.forEach { sale ->
            card(sale.productName, "${qty(sale.qty)} ${unitOf(sale.productId)} • فروش نسیه به ${sale.customer}", "${sale.date}\nتوضیح: ${sale.note.ifBlank { "بدون توضیح" }}")
        }
    }

    private fun creditPage() {
        section("فروش نسیه به مشتری")
        smallNote("تمام خریدهای هر مشتری، حتی اگر در چند روز و چند نوبت انجام شده باشند، در یک حساب نمایش داده می‌شوند. با دریافت وجه، مبلغ به ترتیب از قدیمی‌ترین بدهی همان مشتری کم می‌شود.")
        action("＋ ثبت فروش نسیه جدید") { creditSaleDialog() }
        action("＋ دریافت وجه از مشتری") { customerPaymentDialog() }
        section("جستجوی مشتری")
        val customerSearch = input("نام کامل یا بخشی از نام مشتری")
        content.addView(customerSearch)
        val customerResults = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(customerResults)
        fun refreshCustomerResults() {
            customerResults.removeAllViews()
            val query = normalizeSearch(customerSearch.text.toString())
            val groups = creditSales.groupBy { customerKey(it.customer) }
                .toList()
                // فقط مشتریانی که هنوز مانده بدهی دارند در فهرست فعال دیده شوند.
                .filter { (_, sales) -> sales.sumOf { saleBalance(it.id) } > 0L }
                .filter { (_, sales) -> query.isBlank() || sales.any { normalizeSearch(it.customer).contains(query) } }
                .sortedByDescending { (_, sales) -> sales.sumOf { saleBalance(it.id) } }
            if (groups.isEmpty()) {
                customerResults.addView(text(
                    if (query.isBlank()) "هنوز فروش نسیه‌ای ثبت نشده است." else "مشتری‌ای با این نام پیدا نشد.",
                    16, 0xFF7B817C.toInt()
                ))
                return
            }
            groups.forEach { (key, sales) ->
                val customerName = sales.minByOrNull { it.id }?.customer?.trim().orEmpty()
                val total = sales.sumOf { it.total }
                val initialPaid = sales.sumOf { it.paidAtSale }
                val receivedLater = sales.sumOf { sale -> customerPayments.filter { it.saleId == sale.id }.sumOf { it.amount } }
                val balance = sales.sumOf { saleBalance(it.id) }
                val box = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(14), dp(11), dp(14), dp(10))
                    background = rounded(Color.WHITE, 15, 0xFFE8E2D6.toInt())
                }
                box.addView(text(customerName, 18, 0xFF6F786F.toInt(), true))
                box.addView(text("مانده بدهی: ${money(balance)}", 20, GREEN, true))
                box.addView(text(
                    "تعداد خریدها: ${sales.size} مورد | جمع خریدها: ${money(total)} تومان\\n" +
                    "دریافت هنگام خرید: ${money(initialPaid)} تومان | پرداخت‌های بعدی: ${money(receivedLater)} تومان",
                    14, 0xFF606960.toInt()
                ))
                val detailButton = TextView(this).apply {
                    text = "مشاهده ریز حساب"; gravity = Gravity.CENTER
                    textSize = 15f; setTextColor(GREEN); setPadding(dp(8), dp(10), dp(8), dp(8))
                    setOnClickListener { showCustomerAccount(key) }
                }
                box.addView(detailButton)
                if (balance > 0L) {
                    val payButton = TextView(this).apply {
                        text = "＋ دریافت وجه"; gravity = Gravity.CENTER
                        textSize = 15f; setTextColor(GREEN); setPadding(dp(8), dp(8), dp(8), dp(8))
                        background = rounded(CREAM, 9, GOLD)
                        setOnClickListener { customerPaymentDialog(key) }
                    }
                    box.addView(payButton)
                }
                customerResults.addView(box, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
            }
        }
        customerSearch.addTextChangedListener(simpleWatcher { refreshCustomerResults() })
        refreshCustomerResults()
    }

    private fun customerKey(name: String): String = name.trim()
        .replace(Regex("\\s+"), " ")
        .replace('ي', 'ی').replace('ك', 'ک').lowercase(Locale.ROOT)

    private fun showCustomerAccount(key: String) {
        val sales = creditSales.filter { customerKey(it.customer) == key }.sortedBy { it.id }
        if (sales.isEmpty()) return toast("حساب مشتری پیدا نشد")
        val customerName = sales.first().customer.trim()
        val total = sales.sumOf { it.total }
        val initialPaid = sales.sumOf { it.paidAtSale }
        val laterPaid = sales.sumOf { sale -> customerPayments.filter { it.saleId == sale.id }.sumOf { it.amount } }
        val totalPaid = initialPaid + laterPaid
        val balance = sales.sumOf { saleBalance(it.id) }
        val summary = buildString {
            append("جمع خریدها: ${money(total)} تومان\n")
            append("مجموع پرداختی: ${money(totalPaid)} تومان\n")
            append("مانده بدهی: ${money(balance)} تومان")
        }
        AlertDialog.Builder(this).setTitle("خلاصه حساب $customerName")
            .setMessage(summary)
            .setPositiveButton("دریافت وجه") { _, _ ->
                if (balance > 0L) customerPaymentDialog(key)
                else toast("این حساب تسویه شده است")
            }
            .setNeutralButton("مشاهده سوابق خرید") { _, _ -> showCustomerPurchaseHistory(key) }
            .setNegativeButton("بستن", null)
            .show()
    }

    private fun showCustomerPurchaseHistory(key: String) {
        val allSales = creditSales.filter { customerKey(it.customer) == key }.sortedBy { it.id }
        if (allSales.isEmpty()) return toast("سابقه‌ای برای این مشتری پیدا نشد")
        val customerName = allSales.first().customer.trim()
        // خریدهای تسویه‌شده در فهرست سوابق خرید نمایش داده نمی‌شوند.
        val unpaidSales = allSales.filter { saleBalance(it.id) > 0L }
        // پرداخت‌ها مستقل از وضعیت تسویه خرید، همگی در سابقه باقی می‌مانند.
        val payments = customerPayments
            .filter { payment -> allSales.any { it.id == payment.saleId } }
            .sortedBy { it.id }
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }

        list.addView(text("خریدهای دارای مانده بدهی", 17, GREEN, true))
        if (unpaidSales.isEmpty()) {
            list.addView(text("در حال حاضر هیچ خریدِ تسویه‌نشده‌ای وجود ندارد.", 14, 0xFF6F786F.toInt()))
        }
        unpaidSales.forEach { sale ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(10), dp(12), dp(8))
                background = rounded(Color.WHITE, 12, 0xFFE8E2D6.toInt())
            }
            row.addView(text(sale.date, 13, 0xFF6F786F.toInt()))
            row.addView(text(sale.productName, 17, GREEN, true))
            row.addView(text("مقدار: ${qty(sale.qty)} ${unitOf(sale.productId)}", 15, INK))
            row.addView(text("مبلغ خرید: ${money(sale.total)} تومان", 15, INK))
            row.addView(text("مانده این خرید: ${money(saleBalance(sale.id))} تومان", 16, GREEN, true))
            val edit = TextView(this).apply {
                text = "✎ ویرایش این خرید"
                gravity = Gravity.CENTER
                textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(GREEN)
                setPadding(dp(8), dp(9), dp(8), dp(5))
                setOnClickListener { editCreditSaleDialog(sale) }
            }
            row.addView(edit)
            val delete = TextView(this).apply {
                text = "حذف این خرید"
                gravity = Gravity.CENTER
                textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.RED)
                setPadding(dp(8), dp(7), dp(8), dp(8))
                setOnClickListener { deleteCreditSale(sale) }
            }
            row.addView(delete)
            list.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        }

        list.addView(text("پرداخت‌های قبلی مشتری", 17, GREEN, true).apply {
            setPadding(0, dp(12), 0, dp(6))
        })
        if (payments.isEmpty()) {
            list.addView(text("پرداختی برای این مشتری ثبت نشده است.", 14, 0xFF6F786F.toInt()))
        } else {
            payments.forEach { payment ->
                val relatedSale = allSales.firstOrNull { it.id == payment.saleId }
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(12), dp(9), dp(12), dp(8))
                    background = rounded(CREAM, 10, GOLD)
                }
                row.addView(text("${payment.date}  •  پرداخت ${money(payment.amount)} تومان", 15, GREEN, true))
                if (relatedSale != null) row.addView(text("بابت خرید: ${relatedSale.productName} (${relatedSale.date})", 13, INK))
                if (payment.note.isNotBlank()) row.addView(text("توضیح: ${payment.note}", 13, 0xFF606960.toInt()))
                list.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
            }
        }

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(list)
            layoutParams = LinearLayout.LayoutParams(-1, dp(440))
        }
        AlertDialog.Builder(this).setTitle("سوابق خرید و پرداخت $customerName")
            .setView(scroll)
            .setPositiveButton("بستن", null)
            .setNeutralButton("دریافت وجه") { _, _ ->
                val balance = allSales.sumOf { saleBalance(it.id) }
                if (balance > 0L) customerPaymentDialog(key)
                else toast("این حساب تسویه شده است")
            }
            .show()
    }

    private fun expensesPage() {
        section("سایر هزینه‌های فروشگاه")
        smallNote("هزینه‌هایی مثل خرید پلاستیک، اجاره، حمل‌ونقل، قبض‌ها و سایر مخارج را اینجا ثبت کنید. مبلغ هزینه از موجودی پول نقد کم می‌شود.")
        action("＋ ثبت هزینه جدید") { otherExpenseDialog() }
        section("جمع هزینه‌های ثبت‌شده")
        card("مجموع سایر هزینه‌ها", "${money(otherExpenses.sumOf { it.amount })} تومان", "تعداد هزینه‌ها: ${otherExpenses.size} مورد")
        section("سوابق هزینه‌ها")
        if (otherExpenses.isEmpty()) empty("هنوز هزینه‌ای ثبت نشده است.")
        otherExpenses.sortedByDescending { it.id }.forEach { expense ->
            card(expense.title, "${money(expense.amount)} تومان", "تاریخ: ${expense.date}" + if (expense.note.isBlank()) "" else "\nتوضیحات: ${expense.note}")
            action("حذف این هزینه") {
                AlertDialog.Builder(this).setMessage("این هزینه حذف شود؟").setNegativeButton("انصراف", null).setPositiveButton("حذف") { _, _ ->
                    otherExpenses.removeAll { it.id == expense.id }; saveData(); showPage("expenses"); toast("هزینه حذف شد")
                }.show()
            }
        }
    }

    private fun otherExpenseDialog() {
        val box = formBox()
        val title = input("عنوان هزینه؛ مثل خرید پلاستیک یا اجاره")
        val amount = input("مبلغ هزینه به تومان", number = true)
        val date = input("تاریخ (شمسی)").apply { setText(today()) }
        val note = input("توضیحات (اختیاری)")
        box.addView(title); box.addView(amount); addLiveWords(box, amount); box.addView(date); box.addView(note)
        showForm("ثبت سایر هزینه‌ها", box) {
            val name = title.text.toString().trim()
            val value = parseMoney(amount.text.toString())
            if (name.isBlank()) return@showForm invalid("عنوان هزینه را وارد کنید")
            if (value <= 0L) return@showForm invalid("مبلغ هزینه باید بیشتر از صفر باشد")
            if (value > cashBalance()) return@showForm invalid("موجودی نقدی کافی نیست. موجودی فعلی: ${money(cashBalance())} تومان")
            otherExpenses.add(OtherExpense(id(), name, value, date.text.toString().trim(), note.text.toString().trim()))
            saveData(); showPage("expenses"); toast("هزینه ثبت شد و از موجودی نقدی کسر شد")
        }
    }

    private fun reportsPage() {
        section("گزارش‌های مالی")
        smallNote("گزارش PDF شامل خلاصه نقدینگی، بدهی تأمین‌کنندگان، طلب مشتریان، موجودی کالا و سوابق خرید و قیمت‌هاست.")
        action("ساخت گزارش کامل PDF") { startPdfExport() }
        action("انتخاب پوشه پشتیبان ماهانه") {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
            startActivityForResult(intent, 7412)
        }
        action("ایجاد پشتیبان فوری") {
            val ok = KarimehBackup.createBackup(this, false)
            toast(if (ok) "پشتیبان با موفقیت ساخته شد" else "ابتدا پوشه پشتیبان را انتخاب کنید")
        }
        action("بازیابی اطلاعات از فایل پشتیبان") {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "application/json"
            }
            startActivityForResult(intent, 7414)
        }
        section("خلاصه گزارش")
        card("نقدینگی", "${money(cashBalance())} تومان")
        card("بدهی تأمین‌کنندگان", "${money(totalSupplierDebt())} تومان")
        card("طلب مشتریان", "${money(totalReceivable())} تومان")
    }

    private fun capitalDialog() {
        val box = formBox(); val date = input("تاریخ (شمسی)").apply { setText(today()) }; val amount = input("مبلغ آورده به تومان", number = true); val note = input("توضیحات (اختیاری)")
        box.addView(date); box.addView(amount); addLiveWords(box, amount); box.addView(note)
        showForm("ثبت آورده", box) {
            val v = parseMoney(amount.text.toString())
            if (v <= 0) return@showForm invalid("مبلغ آورده باید بیشتر از صفر باشد")
            capitals.add(Capital(id(), v, date.text.toString().trim(), note.text.toString())); saveData(); showPage("home"); toast("آورده ثبت شد")
        }
    }

    private fun purchaseDialog(editInvoiceId: Long? = null) {
        data class LineUi(val name: EditText, val unit: Spinner, val qty: EditText, val buy: EditText, val sell: EditText)
        val box = formBox()
        val editingRows = editInvoiceId?.let { invoiceKey -> purchases.filter { it.invoiceId == invoiceKey } }.orEmpty()
        val editingInvoice = editingRows.firstOrNull()
        val oldPaidAmount = editingRows.sumOf { it.cashPaid }
        // نام تأمین‌کننده‌های قبلی هنگام تایپ پیشنهاد می‌شود.
        val supplier = AutoCompleteTextView(this).apply {
            hint = "نام فروشنده / تأمین‌کننده"
            textSize = 19f
            setTextColor(INK)
            setHintTextColor(0xFF858B86.toInt())
            gravity = Gravity.RIGHT
            inputType = InputType.TYPE_CLASS_TEXT
            threshold = 1
            val savedSupplierNames = suppliers.map { it.name.trim() }
                .filter { it.isNotBlank() }
                .distinctBy { it.lowercase(Locale.ROOT) }
                .sorted()
            setAdapter(ArrayAdapter(this@MainActivity, android.R.layout.simple_dropdown_item_1line, savedSupplierNames))
            editingInvoice?.let { setText(it.supplierName, false) }
            isEnabled = editingInvoice == null
            setOnClickListener {
                if (text.isNotBlank() && adapter.count > 0) showDropDown()
            }
            layoutParams = LinearLayout.LayoutParams(-1, dp(52)).apply { bottomMargin = dp(7) }
        }
        val savedSupplier = editingInvoice?.let { old -> suppliers.firstOrNull { it.id == old.supplierId } }
        val supplierMobile = input("شماره موبایل فروشنده (اختیاری)", number = true).apply { setText(savedSupplier?.mobile.orEmpty()) }
        val supplierCard = input("شماره کارت فروشنده (اختیاری)", number = true).apply { setText(savedSupplier?.cardNumber.orEmpty()) }
        supplier.setOnItemClickListener { _, _, position, _ ->
            val selectedName = supplier.adapter.getItem(position)?.toString().orEmpty()
            suppliers.firstOrNull { it.name.equals(selectedName, true) }?.let { saved ->
                supplierMobile.setText(saved.mobile)
                supplierCard.setText(saved.cardNumber)
            }
        }
        val date = input("تاریخ فاکتور").apply { setText(editingInvoice?.date ?: today()) }
        box.addView(supplier); box.addView(supplierMobile); box.addView(supplierCard); box.addView(date)
        val linesBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(linesBox)
        val totalLabel = text("جمع کل فاکتور: ۰ تومان", 21, GREEN, true)
        val totalWords = text("به حروف: صفر تومان", 16, INK, true)
        box.addView(totalLabel); box.addView(totalWords)
        val cash = input("مبلغی که نقداً پرداخت می‌کنی", number = true).apply { if (editingRows.isNotEmpty()) setText(oldPaidAmount.toString()) }
        val cashWords = text("به حروف: صفر تومان", 16, GREEN, true).apply {
            setPadding(dp(4), dp(5), dp(4), dp(5))
            background = rounded(0xFFEAF1EC.toInt(), 9, 0xFFD5E2D9.toInt())
        }
        // نمایش حروف بالای کادر مبلغ تا با باز شدن صفحه‌کلید پنهان نشود.
        box.addView(cashWords); box.addView(cash)
        val rows = mutableListOf<LineUi>()
        fun refreshInvoiceTotal() {
            val total = rows.sumOf { (parseDouble(it.qty.text.toString()) * parseMoney(it.buy.text.toString())).toLong() }
            totalLabel.text = "جمع کل فاکتور: ${moneyDigits(total)} تومان"
            totalWords.text = "به حروف: ${numberToPersianWords(total)} تومان"
        }
        cash.addTextChangedListener(simpleWatcher { cashWords.text = "به حروف: ${numberToPersianWords(parseMoney(cash.text.toString()))} تومان" })
        fun addLine(existing: Purchase? = null) {
            val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), dp(8), dp(10), dp(8)); background = rounded(Color.WHITE, 12, 0xFFE4DFD3.toInt()) }
            val name = productNameInput().apply { existing?.let { setText(it.productName, false) } }
            val unitOptions = listOf("کیلوگرم", "عدد", "بسته", "گرم", "لیتر")
            val unit = Spinner(this).apply {
                adapter = adapter(unitOptions)
                existing?.let { old ->
                    val oldUnit = products.firstOrNull { it.id == old.productId }?.unit ?: "کیلوگرم"
                    setSelection(unitOptions.indexOf(oldUnit).takeIf { it >= 0 } ?: 0)
                }
            }
            val q = input("مقدار", decimal = true).apply { existing?.let { setText(it.qty.toString()) } }
            val buy = input("قیمت خرید هر واحد به تومان", number = true).apply { existing?.let { setText(it.purchasePrice.toString()) } }
            val sell = input("قیمت فروش هر واحد به تومان", number = true).apply { existing?.let { setText(it.salePrice.toString()) } }
            panel.addView(text("قلم ${rows.size + 1} فاکتور", 15, GREEN, true))
            fun horizontal(vararg views: View) {
                val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
                views.forEach { v -> line.addView(v, LinearLayout.LayoutParams(0, dp(50), 1f).apply { setMargins(dp(2), 0, dp(2), 0) }) }
                panel.addView(line)
            }
            horizontal(name, unit)
            horizontal(q, buy, sell)
            q.hint = "مقدار"
            buy.hint = "خرید/واحد"
            sell.hint = "فروش/واحد"
            linesBox.addView(panel, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
            val row = LineUi(name, unit, q, buy, sell)
            rows.add(row)
            val lineWords = text("خرید: صفر تومان  |  فروش: صفر تومان", 14, INK)
            panel.addView(lineWords)
            val watcher = simpleWatcher {
                refreshInvoiceTotal()
                lineWords.text = "خرید: ${numberToPersianWords(parseMoney(buy.text.toString()))} تومان\nفروش: ${numberToPersianWords(parseMoney(sell.text.toString()))} تومان"
            }
            q.addTextChangedListener(watcher); buy.addTextChangedListener(watcher); sell.addTextChangedListener(watcher)
            refreshInvoiceTotal()
        }
        val add = TextView(this).apply { text = "＋ افزودن جنس دیگر به همین فاکتور"; textSize = 14f; gravity = Gravity.CENTER; setTextColor(GREEN); setPadding(dp(10), dp(13), dp(10), dp(13)); background = rounded(0xFFEAF1EC.toInt(), 12, GREEN); setOnClickListener { addLine() } }
        box.addView(add)
        if (editingRows.isNotEmpty()) editingRows.forEach { addLine(it) } else addLine()
        showForm(if (editingInvoice == null) "ثبت فاکتور خرید چندقلمی" else "ویرایش فاکتور خرید", box) {
            val sn = supplier.text.toString().trim()
            val invoiceDate = date.text.toString().trim()
            if (sn.isBlank() || invoiceDate.isBlank()) return@showForm invalid("نام تأمین‌کننده و تاریخ فاکتور را وارد کنید")
            if (rows.isEmpty()) return@showForm invalid("حداقل یک کالا به فاکتور اضافه کنید")
            val parsed = rows.map { row ->
                val n = row.name.text.toString().trim(); val q = parseDouble(row.qty.text.toString())
                val bp = parseMoney(row.buy.text.toString()); val sp = parseMoney(row.sell.text.toString())
                if (n.isBlank() || q <= 0 || bp <= 0 || sp <= 0) return@showForm invalid("نام، مقدار و قیمت خرید و فروش همه کالاها را کامل کنید")
                Triple(row, n, (q * bp).toLong()) to Triple(q, bp, sp)
            }
            val total = parsed.sumOf { it.first.third }
            val cp = parseMoney(cash.text.toString())
            if (cp < 0 || cp > total) return@showForm invalid("پرداخت نقدی نباید از مبلغ کل فاکتور بیشتر باشد: ${money(total)} تومان")
            val availableForEdit = cashBalance() + oldPaidAmount
            if (cp > availableForEdit) return@showForm invalid("نقدینگی کافی نیست. موجودی قابل استفاده: ${money(availableForEdit)} تومان")
            val s = suppliers.firstOrNull { it.name.equals(sn, true) }?.let { old ->
                val updated = old.copy(mobile = supplierMobile.text.toString().trim().ifBlank { old.mobile }, cardNumber = supplierCard.text.toString().trim().ifBlank { old.cardNumber })
                suppliers[suppliers.indexOf(old)] = updated
                updated
            } ?: Supplier(id(), sn, supplierMobile.text.toString().trim(), supplierCard.text.toString().trim()).also { suppliers.add(it) }
            val invoiceId = editInvoiceId ?: id()
            if (editInvoiceId != null) purchases.removeAll { it.invoiceId == editInvoiceId }
            var remainingCash = cp
            parsed.forEach { item ->
                val row = item.first.first; val name = item.first.second; val values = item.second
                val q = values.first; val bp = values.second; val sp = values.third
                val lineTotal = item.first.third
                val allocated = minOf(remainingCash, lineTotal)
                remainingCash -= allocated
                val unitName = row.unit.selectedItem.toString()
                val product = products.firstOrNull { it.name.equals(name, true) } ?: Product(id(), name, unitName).also { products.add(it) }
                purchases.add(Purchase(id(), s.id, s.name, product.id, product.name, q, bp, sp, allocated, invoiceDate, invoiceId))
            }
            saveData(); showPage("purchase")
            toast(if (editInvoiceId == null) "فاکتور ثبت شد؛ کل: ${money(total)} تومان، پرداخت: ${money(cp)} تومان، بدهی: ${money(total - cp)} تومان" else "فاکتور خرید با موفقیت ویرایش شد")
        }
    }

    private fun settleSupplierInOneTap(supplier: Supplier) {
        val balance = supplierBalance(supplier.id)
        if (balance <= 0L) {
            toast("این تأمین‌کننده بدهی تسویه‌نشده‌ای ندارد")
            return
        }
        val cash = cashBalance()
        if (cash < balance) {
            toast("موجودی نقدی کافی نیست؛ مانده بدهی ${money(balance)} تومان و موجودی نقد ${money(cash)} تومان است")
            return
        }
        supplierPayments.add(
            SupplierPayment(id(), supplier.id, balance, today(), "تسویه کامل بدهی با یک کلیک")
        )
        saveData()
        showPage("suppliers")
        toast("بدهی ${supplier.name} به مبلغ ${money(balance)} تومان به‌طور کامل تسویه شد")
    }

    private fun supplierPaymentDialog(prefill: Long? = null) {
        val box = formBox()
        val date = input("تاریخ پرداخت (شمسی)").apply { setText(today()) }
        val names = suppliers.map { it.name }
        val spinner = Spinner(this).apply { adapter = adapter(if (names.isEmpty()) listOf("تأمین‌کننده‌ای ثبت نشده") else names) }
        if (prefill != null) spinner.setSelection(suppliers.indexOfFirst { it.id == prefill }.coerceAtLeast(0))
        val add = TextView(this).apply {
            text = "＋ افزودن تأمین‌کننده جدید"; gravity = Gravity.CENTER; textSize = 16f; typeface = Typeface.DEFAULT_BOLD; setTextColor(GREEN)
            setPadding(dp(10), dp(12), dp(10), dp(12)); background = rounded(CREAM, 10, GOLD)
            setOnClickListener {
                supplierDialog(afterSave = { saved ->
                    val updated = suppliers.map { it.name }
                    spinner.adapter = adapter(updated)
                    spinner.setSelection(suppliers.indexOfFirst { it.id == saved.id }.coerceAtLeast(0))
                })
            }
        }
        val amount = input("مبلغ پرداخت به تومان", number = true); val note = input("توضیحات (اختیاری)")
        box.addView(date); box.addView(spinner); box.addView(add); box.addView(amount); addLiveWords(box, amount); box.addView(note)
        showForm("تسویه بدهی تأمین‌کننده", box) {
            val s = suppliers.getOrNull(spinner.selectedItemPosition) ?: return@showForm invalid("ابتدا تأمین‌کننده را اضافه و انتخاب کن")
            val v = parseMoney(amount.text.toString()); val balance = supplierBalance(s.id)
            if (balance <= 0) return@showForm invalid("برای این تأمین‌کننده بدهی ثبت‌شده‌ای وجود ندارد. ابتدا خرید را به نام او ثبت کن.")
            if (v <= 0 || v > balance) return@showForm invalid("مبلغ باید بیشتر از صفر و حداکثر برابر مانده بدهی (${money(balance)}) باشد")
            if (v > cashBalance()) return@showForm invalid("نقدینگی کافی نیست. موجودی فعلی: ${money(cashBalance())} تومان")
            supplierPayments.add(SupplierPayment(id(), s.id, v, date.text.toString().trim(), note.text.toString())); saveData(); showPage("suppliers"); toast("پرداخت ثبت شد")
        }
    }

    private fun syncAutomaticNeedItems() {
        var changed = false
        // When a previously stocked product is replenished, clear its automatic restock reminder.
        val replenishedIds = products.filter { stockOf(it.id) > 0.0000001 }.map { it.id }.toSet()
        if (needItems.removeAll { it.sourceProductId != 0L && it.sourceProductId in replenishedIds }) changed = true
        // Products that had at least one purchase and are now out of stock are added automatically.
        products.filter { product ->
            purchases.any { it.productId == product.id } && stockOf(product.id) <= 0.0000001
        }.forEach { product ->
            if (needItems.none { it.sourceProductId == product.id }) {
                needItems.add(NeedItem(id(), product.name, 0.0, product.unit,
                    "موجودی کالا به صفر رسیده است", "ضروری", product.id, false))
                changed = true
            }
        }
        if (changed) saveData()
    }

    private fun needsPage() {
        section("لیست اقلام موردنیاز فروشگاه")
        smallNote("کالاهایی که موجودی‌شان به صفر برسد خودکار به این فهرست اضافه می‌شوند. با ثبت خرید و افزایش موجودی، یادآور خودکار آن کالا از فهرست فعال خارج می‌شود. کالاهای جدید را هم می‌توانی دستی اضافه کنی.")
        action("＋ افزودن کالای جدید به لیست خرید") { needItemDialog() }
        val active = needItems.filter { !it.done }.sortedWith(compareBy<NeedItem> { if (it.priority == "ضروری") 0 else 1 }.thenBy { it.id })
        section("اقلامی که باید تهیه شوند (${active.size})")
        if (active.isEmpty()) empty("فعلاً کالای موردنیازی ثبت نشده است.")
        active.forEach { item ->
            val source = if (item.sourceProductId == 0L) "افزوده‌شده توسط شما" else "اتمام موجودی خودکار"
            card(item.name, if (item.quantity > 0.0) "مقدار موردنیاز: ${qty(item.quantity)} ${item.unit}" else "مقدار خرید هنوز مشخص نشده • ${item.unit}", "$source • اولویت: ${item.priority}${if (item.note.isNotBlank()) "\n${item.note}" else ""}")
            action("ویرایش ${item.name}") { needItemDialog(item) }
            action("✓ تهیه شد: ${item.name}") {
                val index = needItems.indexOfFirst { it.id == item.id }
                if (index >= 0) needItems[index] = needItems[index].copy(done = true)
                saveData(); showPage("needs"); toast("این قلم به سوابق اقلام تهیه‌شده منتقل شد")
            }
            action("حذف از لیست: ${item.name}") {
                AlertDialog.Builder(this).setTitle("حذف قلم").setMessage("«${item.name}» از لیست اقلام موردنیاز حذف شود؟")
                    .setNegativeButton("انصراف", null).setPositiveButton("حذف / نادیده‌گرفتن") { _, _ ->
                        if (item.sourceProductId != 0L) {
                            val index = needItems.indexOfFirst { it.id == item.id }
                            if (index >= 0) needItems[index] = needItems[index].copy(done = true)
                        } else {
                            needItems.removeAll { it.id == item.id }
                        }
                        saveData(); showPage("needs")
                    }.show()
            }
        }
        val completed = needItems.filter { it.done }.sortedByDescending { it.id }
        section("سوابق اقلام تهیه‌شده (${completed.size})")
        if (completed.isEmpty()) empty("هنوز قلمی به‌عنوان تهیه‌شده علامت‌گذاری نشده است.")
        completed.forEach { item ->
            card(item.name, "تهیه‌شده", if (item.sourceProductId == 0L) "ثبت دستی" else "یادآور اتمام موجودی")
            action("بازگرداندن به لیست خرید: ${item.name}") {
                val index = needItems.indexOfFirst { it.id == item.id }
                if (index >= 0) needItems[index] = needItems[index].copy(done = false)
                saveData(); showPage("needs")
            }
        }
    }

    private fun needItemDialog(existing: NeedItem? = null) {
        val box = formBox()
        val name = productNameInput().apply { setText(existing?.name.orEmpty(), false) }
        val quantity = input("مقدار موردنیاز (اختیاری)", decimal = true).apply {
            if (existing != null && existing.quantity > 0.0) setText(qty(existing.quantity))
        }
        val units = listOf("کیلوگرم", "عدد", "بسته", "گرم", "لیتر")
        val unit = Spinner(this).apply { adapter = adapter(units) }
        val selectedUnit = units.indexOf(existing?.unit).takeIf { it >= 0 } ?: 0
        unit.setSelection(selectedUnit)
        val priority = Spinner(this).apply { adapter = adapter(listOf("ضروری", "معمولی")); setSelection(if (existing?.priority == "معمولی") 1 else 0) }
        val note = input("توضیحات (اختیاری)").apply { setText(existing?.note.orEmpty()) }
        box.addView(name); box.addView(quantity); box.addView(text("واحد کالا", 15, INK, true)); box.addView(unit)
        box.addView(text("اولویت خرید", 15, INK, true)); box.addView(priority); box.addView(note)
        showForm(if (existing == null) "افزودن قلم موردنیاز" else "ویرایش قلم موردنیاز", box) {
            val n = name.text.toString().trim()
            val q = parseDouble(quantity.text.toString())
            if (n.isBlank()) return@showForm invalid("نام کالا را وارد کن")
            if (q < 0.0) return@showForm invalid("مقدار نمی‌تواند منفی باشد")
            val saved = NeedItem(
                existing?.id ?: id(), n, q, unit.selectedItem.toString(), note.text.toString().trim(),
                priority.selectedItem.toString(), existing?.sourceProductId ?: 0L, false
            )
            if (existing == null) needItems.add(saved) else {
                val index = needItems.indexOfFirst { it.id == existing.id }
                if (index >= 0) needItems[index] = saved
            }
            saveData(); showPage("needs"); toast(if (existing == null) "به لیست اقلام موردنیاز اضافه شد" else "قلم موردنیاز ویرایش شد")
        }
    }

    private fun productDialog() {
        val box = formBox(); val name = productNameInput(); val unit = Spinner(this).apply { adapter = adapter(listOf("کیلوگرم", "عدد", "بسته", "گرم", "لیتر")) }
        box.addView(name); box.addView(unit)
        showForm("افزودن کالا", box) {
            val n = name.text.toString().trim(); if (n.isBlank()) return@showForm invalid("نام کالا را وارد کنید")
            if (products.any { it.name.equals(n, true) }) return@showForm invalid("این کالا قبلاً ثبت شده است")
            products.add(Product(id(), n, unit.selectedItem.toString())); saveData(); showPage("inventory"); toast("کالا اضافه شد")
        }
    }

    private fun deleteProduct(product: Product) {
        val hasHistory = purchases.any { it.productId == product.id } ||
            creditSales.any { it.productId == product.id } ||
            stockAdjustments.any { it.productId == product.id }
        val message = if (hasHistory) {
            "کالای «${product.name}» از فهرست موجودی حذف می‌شود، اما سوابق خرید، فروش و تغییرات موجودی آن برای حفظ گزارش‌های مالی باقی می‌ماند. ادامه می‌دهی؟"
        } else {
            "کالای «${product.name}» حذف شود؟"
        }
        AlertDialog.Builder(this).setTitle("حذف کالا")
            .setMessage(message)
            .setNegativeButton("انصراف", null)
            .setPositiveButton("حذف از فهرست") { _, _ ->
                products.removeAll { it.id == product.id }
                saveData()
                showPage(if (page == "home") "home" else "inventory")
                toast("کالا از فهرست حذف شد؛ سوابق مالی حفظ شدند")
            }.show()
    }

    private fun stockAdjustmentDialog(productId: Long) {
        val product = products.firstOrNull { it.id == productId } ?: return
        val box = formBox()
        val current = stockOf(productId)
        val quantity = input("مقدار کاهشی به ${product.unit}", decimal = true)
        val date = input("تاریخ (شمسی)").apply { setText(today()) }
        val saleType = Spinner(this).apply {
            adapter = adapter(listOf("کاهش عادی موجودی", "ثبت ضایعات", "فروش نقدی", "فروش نسیه"))
            setSelection(0)
        }
        val customer = customerInput("نام مشتری (برای فروش نسیه)")
        val lastSalePrice = purchases.lastOrNull { it.productId == productId }?.salePrice ?: 0L
        val salePrice = input("قیمت فروش هر ${product.unit} به تومان", number = true).apply { if (lastSalePrice > 0L) setText(lastSalePrice.toString()) }
        val paid = input("مبلغ دریافتی نقدی هنگام فروش نسیه (اختیاری)", number = true)
        val saleTotal = text("مبلغ کل فروش: صفر تومان", 17, GREEN, true)
        val averageCost = weightedAverageCost(productId)
        val profitPreview = text("سود ناخالص تقریبی: صفر تومان", 16, GREEN, true)
        val note = input("توضیح یا علت (برای ضایعات، علت خرابی و...) ")
        box.addView(text("موجودی فعلی: ${qty(current)} ${product.unit}", 18, GREEN, true))
        box.addView(text("میانگین موزون بهای خرید هر ${product.unit}: ${money(averageCost)} تومان", 14, INK))
        box.addView(quantity); box.addView(text("نوع عملیات", 15, INK, true)); box.addView(saleType)
        box.addView(customer); box.addView(salePrice); box.addView(saleTotal); box.addView(profitPreview); box.addView(paid); box.addView(date); box.addView(note)
        fun updateVisibility() {
            val mode = saleType.selectedItemPosition
            customer.visibility = if (mode == 3) View.VISIBLE else View.GONE
            salePrice.visibility = if (mode >= 2) View.VISIBLE else View.GONE
            saleTotal.visibility = if (mode >= 2) View.VISIBLE else View.GONE
            profitPreview.visibility = if (mode >= 2) View.VISIBLE else View.GONE
            paid.visibility = if (mode == 3) View.VISIBLE else View.GONE
            val q = parseDouble(quantity.text.toString())
            val total = (q * parseMoney(salePrice.text.toString())).toLong()
            saleTotal.text = "مبلغ کل فروش: ${moneyDigits(total)} تومان"
            val profit = total - (q * averageCost).toLong()
            profitPreview.text = "سود ناخالص تقریبی: ${moneyDigits(profit)} تومان"
            profitPreview.setTextColor(if (profit >= 0L) GREEN else Color.RED)
        }
        saleType.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) = updateVisibility()
        }
        quantity.addTextChangedListener(simpleWatcher { updateVisibility() })
        salePrice.addTextChangedListener(simpleWatcher { updateVisibility() })
        paid.addTextChangedListener(simpleWatcher { updateVisibility() })
        updateVisibility()
        showForm("کاهش موجودی ${product.name}", box) {
            val q = parseDouble(quantity.text.toString())
            if (q <= 0 || q > current) return@showForm invalid("مقدار باید بیشتر از صفر و حداکثر ${qty(current)} باشد")
            val mode = saleType.selectedItemPosition
            val unitPrice = if (mode >= 2) parseMoney(salePrice.text.toString()) else 0L
            if (mode >= 2 && unitPrice <= 0L) return@showForm invalid("قیمت فروش هر واحد را وارد کنید")
            val total = (q * unitPrice).toLong()
            val description = note.text.toString().trim()
            if (mode == 2) {
                val unitCost = weightedAverageCost(productId)
                stockAdjustments.add(StockAdjustment(id(), productId, q, date.text.toString().trim(), description.ifBlank { "فروش نقدی" }, total, unitCost))
            } else if (mode == 3) {
                val customerName = customer.text.toString().trim()
                val received = parseMoney(paid.text.toString())
                if (customerName.isBlank()) return@showForm invalid("نام مشتری را وارد کنید")
                if (received < 0L || received > total) return@showForm invalid("دریافتی اولیه نمی‌تواند از مبلغ کل فروش بیشتر باشد")
                val unitCost = weightedAverageCost(productId)
                creditSales.add(CreditSale(id(), customerName, productId, product.name, q, unitPrice, received, date.text.toString().trim(), description, unitCost))
            } else if (mode == 1) {
                val cost = weightedAverageCost(productId)
                val why = description.ifBlank { "بدون توضیح" }
                stockAdjustments.add(StockAdjustment(id(), productId, q, date.text.toString().trim(), "ضایعات: $why", 0L, cost))
            } else {
                stockAdjustments.add(StockAdjustment(id(), productId, q, date.text.toString().trim(), description.ifBlank { "کاهش عادی موجودی" }, 0L, 0L))
            }
            saveData(); showPage(if (page == "home") "home" else "inventory")
            toast(when (mode) {
                1 -> "ضایعات ثبت شد و از موجودی کسر شد"
                2 -> "فروش نقدی ثبت شد و ${moneyDigits(total)} تومان به موجودی نقد اضافه شد"
                3 -> "فروش نسیه ثبت شد؛ موجودی کم و طلب مشتری ثبت شد"
                else -> "کاهش عادی موجودی ثبت شد"
            })
        }
    }

    private fun salesPage() {
        section("گزارش فروش")
        smallNote("فروش‌های نقدی و نسیه‌ای در این بخش نمایش داده می‌شوند. برای اصلاح یا حذف هر فروش از دکمه‌های همان ردیف استفاده کن.")
        action("＋ ثبت ضایعات کالا") { wasteDialog() }
        section("سوابق ضایعات")
        val wastes = stockAdjustments.filter { it.note.startsWith("ضایعات:") }.sortedByDescending { it.id }
        if (wastes.isEmpty()) empty("هنوز ضایعاتی ثبت نشده است.")
        wastes.forEach { w ->
            val pName = products.firstOrNull { it.id == w.productId }?.name ?: "کالای حذف‌شده"
            card(pName, "${qty(w.quantity)} ${unitOf(w.productId)}", "${w.date} • ${w.note.removePrefix("ضایعات:").trim()} • ارزش تقریبی: ${moneyDigits((w.quantity * w.costPrice).toLong())} تومان")
        }
        section("گزارش فروش")
        val period = Spinner(this).apply { adapter = adapter(listOf("همه فروش‌ها", "فروش روزانه", "فروش هفتگی", "فروش ماهانه")); setSelection(0) }
        content.addView(period, LinearLayout.LayoutParams(-1, dp(52)))
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(panel)
        fun refresh() {
            panel.removeAllViews()
            val todayParts = today().split('/', '-')
            val year = todayParts.getOrNull(0).orEmpty(); val month = todayParts.getOrNull(1).orEmpty(); val day = todayParts.getOrNull(2).orEmpty()
            val mode = period.selectedItemPosition
            fun included(d: String): Boolean {
                val p = d.split('/', '-')
                if (p.size < 3) return false
                return when (mode) {
                    0 -> true
                    1 -> d == today()
                    2 -> p[0] == year && p[1] == month && ((p[2].toIntOrNull() ?: 0) - 1) / 7 == ((day.toIntOrNull() ?: 1) - 1) / 7
                    else -> p[0] == year && p[1] == month
                }
            }
            val cashRows = stockAdjustments.filter { it.cashReceived > 0L && included(it.date) }
            val creditRows = creditSales.filter { included(it.date) }
            val cashTotal = cashRows.sumOf { it.cashReceived }
            val creditTotal = creditRows.sumOf { it.total }
            val qtyTotal = cashRows.sumOf { it.quantity } + creditRows.sumOf { it.qty }
            val cashCost = cashRows.sumOf { (it.quantity * (if (it.costPrice > 0L) it.costPrice else weightedAverageCost(it.productId))).toLong() }
            val creditCost = creditRows.sumOf { (it.qty * (if (it.costPrice > 0L) it.costPrice else weightedAverageCost(it.productId))).toLong() }
            val grossProfit = cashTotal + creditTotal - cashCost - creditCost
            val summary = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(12), dp(14), dp(12)); background = rounded(Color.WHITE, 15, GOLD) }
            summary.addView(text("مجموع فروش: ${moneyDigits(cashTotal + creditTotal)} تومان", 21, GREEN, true))
            summary.addView(text("نقدی: ${moneyDigits(cashTotal)} تومان  |  نسیه: ${moneyDigits(creditTotal)} تومان", 16, INK))
            summary.addView(text("تعداد فاکتورهای فروش: ${cashRows.size + creditRows.size} مورد", 15, INK))
            summary.addView(text("تعداد کالاهای فروخته‌شده: ${qty(qtyTotal)} واحد", 16, GREEN, true))
            summary.addView(text("سود ناخالص تقریبی: ${moneyDigits(grossProfit)} تومان", 18, if (grossProfit >= 0) GREEN else Color.RED, true))
            summary.addView(text("محاسبه سود بر اساس میانگین موزون بهای خرید؛ پیش از کسر هزینه‌های جانبی", 12, INK))
            panel.addView(summary, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
            panel.addView(text("فروش نقدی", 18, GREEN, true))
            if (cashRows.isEmpty()) panel.addView(text("فروش نقدی در این بازه ثبت نشده است", 15, INK))
            cashRows.forEach { a ->
                val cost = if (a.costPrice > 0L) a.costPrice else weightedAverageCost(a.productId)
                val profit = a.cashReceived - (a.quantity * cost).toLong()
                val row = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), dp(8), dp(10), dp(8)); background = rounded(Color.WHITE, 12, 0xFFE8E2D6.toInt()) }
                row.addView(text("${a.date} • ${products.firstOrNull { it.id == a.productId }?.name ?: "کالا"} • ${qty(a.quantity)} واحد • فروش ${moneyDigits(a.cashReceived)} تومان • سود ${moneyDigits(profit)} تومان\nتوضیح: ${a.note.ifBlank { "بدون توضیح" }}", 14, INK))
                val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                val edit = TextView(this).apply { text = "ویرایش"; gravity = Gravity.CENTER; setTextColor(GREEN); setPadding(dp(12), dp(9), dp(12), dp(9)); setOnClickListener { editCashSaleDialog(a) } }
                val delete = TextView(this).apply { text = "حذف فروش"; gravity = Gravity.CENTER; setTextColor(Color.RED); setPadding(dp(12), dp(9), dp(12), dp(9)); setOnClickListener { deleteCashSale(a) } }
                actions.addView(edit, LinearLayout.LayoutParams(0, -2, 1f)); actions.addView(delete, LinearLayout.LayoutParams(0, -2, 1f)); row.addView(actions)
                panel.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(7) })
            }
            panel.addView(text("فروش نسیه", 18, GREEN, true))
            if (creditRows.isEmpty()) panel.addView(text("فروش نسیه در این بازه ثبت نشده است", 15, INK))
            creditRows.forEach { a ->
                val cost = if (a.costPrice > 0L) a.costPrice else weightedAverageCost(a.productId)
                val profit = a.total - (a.qty * cost).toLong()
                val row = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), dp(8), dp(10), dp(8)); background = rounded(Color.WHITE, 12, 0xFFE8E2D6.toInt()) }
                row.addView(text("${a.date} • ${a.customer} • ${a.productName} • ${qty(a.qty)} واحد • فروش ${moneyDigits(a.total)} تومان • سود ${moneyDigits(profit)} تومان\nتوضیح: ${a.note.ifBlank { "بدون توضیح" }}\nمانده این فروش: ${moneyDigits(saleBalance(a.id))} تومان", 14, INK))
                val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                val edit = TextView(this).apply { text = "ویرایش"; gravity = Gravity.CENTER; setTextColor(GREEN); setPadding(dp(12), dp(9), dp(12), dp(9)); setOnClickListener { editCreditSaleDialog(a) } }
                val delete = TextView(this).apply { text = "حذف فروش"; gravity = Gravity.CENTER; setTextColor(Color.RED); setPadding(dp(12), dp(9), dp(12), dp(9)); setOnClickListener { deleteCreditSale(a) } }
                actions.addView(edit, LinearLayout.LayoutParams(0, -2, 1f)); actions.addView(delete, LinearLayout.LayoutParams(0, -2, 1f)); row.addView(actions)
                panel.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(7) })
            }
        }
        period.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) = refresh()
        }
        refresh()
    }

    private fun wasteDialog() {
        if (products.isEmpty()) return toast("ابتدا کالا ثبت کن")
        val box = formBox()
        val spinner = Spinner(this).apply { adapter = adapter(products.map { "${it.name} • موجودی ${qty(stockOf(it.id))} ${it.unit}" }) }
        val quantity = input("مقدار ضایعات", decimal = true)
        val date = input("تاریخ ضایعات (شمسی)").apply { setText(today()) }
        val reason = input("علت ضایعات (مثلاً خرابی، شکستگی یا فساد)")
        box.addView(spinner); box.addView(quantity); box.addView(date); box.addView(reason)
        showForm("ثبت ضایعات کالا", box) {
            val p = products.getOrNull(spinner.selectedItemPosition) ?: return@showForm
            val q = parseDouble(quantity.text.toString())
            val available = stockOf(p.id)
            if (q <= 0.0 || q > available) return@showForm invalid("مقدار ضایعات باید بیشتر از صفر و حداکثر ${qty(available)} ${p.unit} باشد")
            val cost = weightedAverageCost(p.id)
            val why = reason.text.toString().trim().ifBlank { "بدون توضیح" }
            stockAdjustments.add(StockAdjustment(id(), p.id, q, date.text.toString().trim(), "ضایعات: $why", 0L, cost))
            saveData(); showPage("sales"); toast("ضایعات ثبت شد و از موجودی کسر شد")
        }
    }

    private fun editCashSaleDialog(old: StockAdjustment) {
        if (products.isEmpty()) return toast("کالایی برای انتخاب وجود ندارد")
        val box = formBox()
        val spinner = Spinner(this).apply { adapter = adapter(products.map { it.name }); setSelection(products.indexOfFirst { it.id == old.productId }.coerceAtLeast(0)) }
        val quantity = input("مقدار فروش", decimal = true).apply { setText(old.quantity.toString()) }
        val price = input("قیمت فروش هر واحد", number = true).apply { setText(if (old.quantity > 0) (old.cashReceived / old.quantity).toLong().toString() else "0") }
        val date = input("تاریخ فروش (شمسی)").apply { setText(old.date) }
        val note = input("توضیحات").apply { setText(old.note) }
        listOf(spinner, quantity, price, date, note).forEach { box.addView(it) }
        showForm("ویرایش فروش نقدی", box) {
            val p = products.getOrNull(spinner.selectedItemPosition) ?: return@showForm
            val q = parseDouble(quantity.text.toString()); val unitPrice = parseMoney(price.text.toString())
            val available = stockOf(p.id) + if (p.id == old.productId) old.quantity else 0.0
            if (q <= 0.0 || q > available) return@showForm invalid("موجودی کافی نیست؛ حداکثر قابل فروش ${qty(available)} ${p.unit} است")
            if (unitPrice <= 0L) return@showForm invalid("قیمت فروش باید بیشتر از صفر باشد")
            val index = stockAdjustments.indexOfFirst { it.id == old.id }
            if (index < 0) return@showForm
            stockAdjustments[index] = old.copy(productId = p.id, quantity = q, date = date.text.toString().trim(), note = note.text.toString().trim(), cashReceived = (q * unitPrice).toLong(), costPrice = if (p.id == old.productId) old.costPrice else weightedAverageCost(p.id))
            saveData(); showPage("sales"); toast("فروش نقدی اصلاح شد")
        }
    }

    private fun editCreditSaleDialog(old: CreditSale) {
        if (products.isEmpty()) return toast("کالایی برای انتخاب وجود ندارد")
        val box = formBox()
        val customer = customerInput("نام مشتری").apply { setText(old.customer, false) }
        val spinner = Spinner(this).apply { adapter = adapter(products.map { it.name }); setSelection(products.indexOfFirst { it.id == old.productId }.coerceAtLeast(0)) }
        val quantity = input("مقدار فروش نسیه", decimal = true).apply { setText(old.qty.toString()) }
        val price = input("قیمت فروش هر واحد", number = true).apply { setText(old.salePrice.toString()) }
        val paid = input("دریافت نقدی هنگام فروش", number = true).apply { setText(old.paidAtSale.toString()) }
        val date = input("تاریخ فروش (شمسی)").apply { setText(old.date) }
        val note = input("توضیحات").apply { setText(old.note) }
        listOf(customer, spinner, quantity, price, paid, date, note).forEach { box.addView(it) }
        showForm("ویرایش فروش نسیه", box) {
            val p = products.getOrNull(spinner.selectedItemPosition) ?: return@showForm
            val cn = customer.text.toString().trim(); val q = parseDouble(quantity.text.toString()); val unitPrice = parseMoney(price.text.toString()); val received = parseMoney(paid.text.toString())
            if (cn.isBlank() || q <= 0.0 || unitPrice <= 0L || received < 0L) return@showForm invalid("نام مشتری، مقدار و قیمت را بررسی کن")
            val total = (q * unitPrice).toLong()
            val linkedPayments = customerPayments.filter { it.saleId == old.id }.sumOf { it.amount }
            if (received + linkedPayments > total) return@showForm invalid("دریافت اولیه به‌علاوه پرداخت‌های قبلی (${moneyDigits(received + linkedPayments)}) از مبلغ فروش جدید بیشتر است؛ پرداخت‌های قبلی حفظ می‌شوند")
            val available = stockOf(p.id) + if (p.id == old.productId) old.qty else 0.0
            if (q > available) return@showForm invalid("موجودی کافی نیست؛ حداکثر ${qty(available)} ${p.unit} قابل فروش است")
            val index = creditSales.indexOfFirst { it.id == old.id }; if (index < 0) return@showForm
            creditSales[index] = old.copy(customer = cn, productId = p.id, productName = p.name, qty = q, salePrice = unitPrice, paidAtSale = received, date = date.text.toString().trim(), note = note.text.toString().trim(), costPrice = if (p.id == old.productId) old.costPrice else weightedAverageCost(p.id))
            saveData(); showPage("sales"); toast("فروش نسیه اصلاح شد؛ پرداخت‌های قبلی حفظ شدند")
        }
    }

    private fun deleteCashSale(sale: StockAdjustment) {
        AlertDialog.Builder(this).setTitle("حذف فروش نقدی")
            .setMessage("این فروش حذف می‌شود، موجودی کالا برمی‌گردد و مبلغ ثبت‌شده از صندوق کسر خواهد شد. ادامه می‌دهی؟")
            .setNegativeButton("انصراف", null).setPositiveButton("حذف فروش") { _, _ ->
                stockAdjustments.removeAll { it.id == sale.id }; saveData(); showPage("sales"); toast("فروش حذف شد و حساب‌ها اصلاح شدند")
            }.show()
    }

    private fun deleteCreditSale(sale: CreditSale) {
        val payments = customerPayments.filter { it.saleId == sale.id }
        val warning = if (payments.isNotEmpty() || sale.paidAtSale > 0L) {
            "برای این فروش مبلغ ${moneyDigits(sale.paidAtSale + payments.sumOf { it.amount })} تومان دریافت ثبت شده است. با حذف، این دریافت‌ها نیز از حساب صندوق حذف می‌شوند. اگر پول واقعاً دریافت شده، حذف فروش باعث مغایرت صندوق می‌شود. مطمئنی؟"
        } else "این فروش حذف می‌شود، موجودی کالا برمی‌گردد و بدهی مشتری اصلاح می‌شود. ادامه می‌دهی؟"
        AlertDialog.Builder(this).setTitle("حذف فروش نسیه").setMessage(warning)
            .setNegativeButton("انصراف", null).setPositiveButton("حذف فروش") { _, _ ->
                customerPayments.removeAll { it.saleId == sale.id }
                creditSales.removeAll { it.id == sale.id }
                saveData(); showPage("sales"); toast("فروش حذف شد و حساب‌ها اصلاح شدند")
            }.show()
    }

    private fun creditSaleDialog() {
        if (products.isEmpty()) return toast("ابتدا کالا را با ثبت خرید وارد موجودی کنید")
        val box = formBox(); val date = input("تاریخ فروش (شمسی)").apply { setText(today()) }; val customer = customerInput("نام مشتری"); val choices = products.map { it.name }
        val productSpinner = Spinner(this).apply { adapter = adapter(choices) }
        val quantity = input("مقدار فروش نسیه", decimal = true); val price = input("قیمت فروش هر واحد به تومان", number = true); val paid = input("دریافت نقدی هنگام فروش (اختیاری)", number = true)
        listOf(date, customer, productSpinner, quantity, price, paid).forEach { box.addView(it) }
        addLiveWords(box, price); addLiveWords(box, paid)
        showForm("ثبت فروش نسیه", box) {
            val cn = customer.text.toString().trim(); val p = products.firstOrNull { it.name == productSpinner.selectedItem.toString() } ?: return@showForm
            val q = parseDouble(quantity.text.toString()); val sp = parseMoney(price.text.toString()); val received = parseMoney(paid.text.toString())
            if (cn.isBlank() || q <= 0 || sp <= 0) return@showForm invalid("نام مشتری، مقدار و قیمت فروش را بررسی کنید")
            val stock = stockOf(p.id); if (q > stock) return@showForm invalid("موجودی کافی نیست. موجودی فعلی: ${qty(stock)} ${p.unit}")
            val total = (q * sp).toLong(); if (received < 0 || received > total) return@showForm invalid("دریافت اولیه از مبلغ فروش بیشتر است")
            creditSales.add(CreditSale(id(), cn, p.id, p.name, q, sp, received, date.text.toString().trim())); saveData(); showPage("credit"); toast("فروش نسیه ثبت شد")
        }
    }

    private fun customerPaymentDialog(customerKeyFilter: String? = null) {
        val customers = creditSales.groupBy { customerKey(it.customer) }
            .mapValues { (_, sales) -> sales.sumOf { saleBalance(it.id) } }
            .filter { it.value > 0L }
            .toList().sortedBy { (key, _) ->
                creditSales.firstOrNull { customerKey(it.customer) == key }?.id ?: Long.MAX_VALUE
            }
        if (customers.isEmpty()) return toast("طلب باز از مشتری وجود ندارد")
        val selectedCustomers = if (customerKeyFilter == null) customers else customers.filter { it.first == customerKeyFilter }
        if (selectedCustomers.isEmpty()) return toast("این مشتری بدهی باز ندارد")
        val box = formBox()
        val date = input("تاریخ دریافت (شمسی)").apply { setText(today()) }
        val labels = selectedCustomers.map { (key, balance) ->
            val name = creditSales.first { customerKey(it.customer) == key }.customer.trim()
            "$name • مانده کل ${money(balance)} تومان"
        }
        val spinner = Spinner(this).apply { adapter = adapter(labels) }
        val amount = input("مبلغ دریافتی به تومان", number = true)
        val note = input("توضیحات (اختیاری)")
        box.addView(date); box.addView(spinner); box.addView(amount); addLiveWords(box, amount); box.addView(note)
        showForm("دریافت از مشتری", box) {
            val selected = selectedCustomers.getOrNull(spinner.selectedItemPosition) ?: return@showForm
            val key = selected.first
            val v = parseMoney(amount.text.toString())
            val balance = creditSales.filter { customerKey(it.customer) == key }.sumOf { saleBalance(it.id) }
            if (v <= 0L || v > balance) return@showForm invalid("مبلغ باید بیشتر از صفر و حداکثر برابر مانده کل مشتری (${money(balance)}) باشد")

            var remaining = v
            val oldestOpenSales = creditSales.filter { customerKey(it.customer) == key }
                .sortedBy { it.id }
            oldestOpenSales.forEach { sale ->
                if (remaining > 0L) {
                    val due = saleBalance(sale.id)
                    val allocated = minOf(remaining, due)
                    if (allocated > 0L) {
                        customerPayments.add(CustomerPayment(id(), sale.id, allocated, date.text.toString().trim(), note.text.toString().trim()))
                        remaining -= allocated
                    }
                }
            }
            saveData(); showPage("credit"); toast("دریافت مشتری ثبت و از قدیمی‌ترین بدهی‌های او کسر شد")
        }
    }

    private fun cashBalance(): Long = capitals.sumOf { it.amount } - purchases.sumOf { it.cashPaid } - supplierPayments.sumOf { it.amount } + creditSales.sumOf { it.paidAtSale } + customerPayments.sumOf { it.amount } + stockAdjustments.sumOf { it.cashReceived } - otherExpenses.sumOf { it.amount }
    private fun supplierBalance(supplierId: Long): Long = max(0L, purchases.filter { it.supplierId == supplierId }.sumOf { it.debt } - supplierPayments.filter { it.supplierId == supplierId }.sumOf { it.amount } + supplierBalanceAdjustments.filter { it.supplierId == supplierId }.sumOf { it.amount })
    private fun totalSupplierDebt(): Long = suppliers.sumOf { supplierBalance(it.id) }
    private fun saleBalance(saleId: Long): Long { val s = creditSales.firstOrNull { it.id == saleId } ?: return 0; return max(0L, s.debt - customerPayments.filter { it.saleId == saleId }.sumOf { it.amount }) }
    private fun totalReceivable(): Long = creditSales.sumOf { saleBalance(it.id) }
    private fun stockOf(productId: Long): Double = purchases.filter { it.productId == productId }.sumOf { it.qty } - creditSales.filter { it.productId == productId }.sumOf { it.qty } - stockAdjustments.filter { it.productId == productId }.sumOf { it.quantity }

    // Moving weighted-average cost of the stock currently on hand.
    private fun weightedAverageCost(productId: Long): Long {
        var remainingQty = 0.0
        var remainingValue = 0.0
        val events = mutableListOf<Pair<Long, Any>>()
        purchases.filter { it.productId == productId }.forEach { events.add(it.id to it) }
        stockAdjustments.filter { it.productId == productId }.forEach { events.add(it.id to it) }
        creditSales.filter { it.productId == productId }.forEach { events.add(it.id to it) }
        events.sortedBy { it.first }.forEach { (_, event) ->
            when (event) {
                is Purchase -> {
                    remainingQty += event.qty
                    remainingValue += event.total.toDouble()
                }
                is StockAdjustment -> {
                    val used = event.quantity.coerceAtLeast(0.0).coerceAtMost(remainingQty)
                    val avg = if (remainingQty > 0.0) remainingValue / remainingQty else 0.0
                    remainingQty -= used
                    remainingValue = (remainingValue - used * avg).coerceAtLeast(0.0)
                }
                is CreditSale -> {
                    val used = event.qty.coerceAtLeast(0.0).coerceAtMost(remainingQty)
                    val avg = if (remainingQty > 0.0) remainingValue / remainingQty else 0.0
                    remainingQty -= used
                    remainingValue = (remainingValue - used * avg).coerceAtLeast(0.0)
                }
            }
        }
        return if (remainingQty > 0.0000001) (remainingValue / remainingQty).toLong() else 0L
    }

    private fun unitOf(productId: Long): String = products.firstOrNull { it.id == productId }?.unit ?: "واحد"

    private fun saveData() {
        val root = JSONObject()
        fun <T> putArray(key: String, list: List<T>, make: (T) -> JSONObject) { val a = JSONArray(); list.forEach { a.put(make(it)) }; root.put(key, a) }
        putArray("capitals", capitals) { JSONObject().put("id", it.id).put("amount", it.amount).put("date", it.date).put("note", it.note) }
        putArray("suppliers", suppliers) { JSONObject().put("id", it.id).put("name", it.name).put("mobile", it.mobile).put("cardNumber", it.cardNumber) }
        putArray("products", products) { JSONObject().put("id", it.id).put("name", it.name).put("unit", it.unit) }
        putArray("purchases", purchases) { JSONObject().put("id", it.id).put("supplierId", it.supplierId).put("supplierName", it.supplierName).put("productId", it.productId).put("productName", it.productName).put("qty", it.qty).put("purchasePrice", it.purchasePrice).put("salePrice", it.salePrice).put("cashPaid", it.cashPaid).put("date", it.date).put("invoiceId", it.invoiceId) }
        putArray("supplierPayments", supplierPayments) { JSONObject().put("id", it.id).put("supplierId", it.supplierId).put("amount", it.amount).put("date", it.date).put("note", it.note) }
        putArray("supplierBalanceAdjustments", supplierBalanceAdjustments) { JSONObject().put("id", it.id).put("supplierId", it.supplierId).put("amount", it.amount).put("date", it.date).put("note", it.note) }
        putArray("creditSales", creditSales) { JSONObject().put("id", it.id).put("customer", it.customer).put("productId", it.productId).put("productName", it.productName).put("qty", it.qty).put("salePrice", it.salePrice).put("paidAtSale", it.paidAtSale).put("date", it.date).put("note", it.note).put("costPrice", it.costPrice) }
        putArray("customerPayments", customerPayments) { JSONObject().put("id", it.id).put("saleId", it.saleId).put("amount", it.amount).put("date", it.date).put("note", it.note) }
        putArray("stockAdjustments", stockAdjustments) { JSONObject().put("id", it.id).put("productId", it.productId).put("quantity", it.quantity).put("date", it.date).put("note", it.note).put("cashReceived", it.cashReceived).put("costPrice", it.costPrice) }
        putArray("otherExpenses", otherExpenses) { JSONObject().put("id", it.id).put("title", it.title).put("amount", it.amount).put("date", it.date).put("note", it.note) }
        putArray("needItems", needItems) { JSONObject().put("id", it.id).put("name", it.name).put("quantity", it.quantity).put("unit", it.unit).put("note", it.note).put("priority", it.priority).put("sourceProductId", it.sourceProductId).put("done", it.done) }
        val draftArray = JSONArray()
        productNameDrafts.forEach { draftArray.put(it) }
        root.put("productNameDrafts", draftArray)
        prefs.edit().putString(DATA_KEY, root.toString()).apply()
    }

    private fun loadData() {
        try {
            val r = JSONObject(prefs.getString(DATA_KEY, "{}") ?: "{}")
            fun array(key: String) = r.optJSONArray(key) ?: JSONArray()
            for (i in 0 until array("capitals").length()) { val o = array("capitals").getJSONObject(i); capitals.add(Capital(o.getLong("id"), o.getLong("amount"), o.optString("date"), o.optString("note"))) }
            for (i in 0 until array("suppliers").length()) { val o = array("suppliers").getJSONObject(i); suppliers.add(Supplier(o.getLong("id"), o.getString("name"), o.optString("mobile"), o.optString("cardNumber"))) }
            for (i in 0 until array("products").length()) { val o = array("products").getJSONObject(i); products.add(Product(o.getLong("id"), o.getString("name"), o.optString("unit", "کیلوگرم"))) }
            for (i in 0 until array("purchases").length()) { val o = array("purchases").getJSONObject(i); purchases.add(Purchase(o.getLong("id"), o.getLong("supplierId"), o.getString("supplierName"), o.getLong("productId"), o.getString("productName"), o.getDouble("qty"), o.getLong("purchasePrice"), o.getLong("salePrice"), o.getLong("cashPaid"), o.getString("date"), o.optLong("invoiceId", o.getLong("id")))) }
            for (i in 0 until array("supplierPayments").length()) { val o = array("supplierPayments").getJSONObject(i); supplierPayments.add(SupplierPayment(o.getLong("id"), o.getLong("supplierId"), o.getLong("amount"), o.getString("date"), o.optString("note"))) }
            for (i in 0 until array("supplierBalanceAdjustments").length()) { val o = array("supplierBalanceAdjustments").getJSONObject(i); supplierBalanceAdjustments.add(SupplierBalanceAdjustment(o.getLong("id"), o.getLong("supplierId"), o.getLong("amount"), o.optString("date"), o.optString("note"))) }
            for (i in 0 until array("creditSales").length()) { val o = array("creditSales").getJSONObject(i); creditSales.add(CreditSale(o.getLong("id"), o.getString("customer"), o.getLong("productId"), o.getString("productName"), o.getDouble("qty"), o.getLong("salePrice"), o.getLong("paidAtSale"), o.getString("date"), o.optString("note", ""), o.optLong("costPrice", 0L))) }
            for (i in 0 until array("customerPayments").length()) { val o = array("customerPayments").getJSONObject(i); customerPayments.add(CustomerPayment(o.getLong("id"), o.getLong("saleId"), o.getLong("amount"), o.getString("date"), o.optString("note"))) }
            for (i in 0 until array("stockAdjustments").length()) { val o = array("stockAdjustments").getJSONObject(i); stockAdjustments.add(StockAdjustment(o.getLong("id"), o.getLong("productId"), o.getDouble("quantity"), o.optString("date"), o.optString("note"), o.optLong("cashReceived", 0L), o.optLong("costPrice", 0L))) }
            for (i in 0 until array("otherExpenses").length()) { val o = array("otherExpenses").getJSONObject(i); otherExpenses.add(OtherExpense(o.getLong("id"), o.optString("title"), o.getLong("amount"), o.optString("date"), o.optString("note"))) }
            for (i in 0 until array("needItems").length()) { val o = array("needItems").getJSONObject(i); needItems.add(NeedItem(o.getLong("id"), o.optString("name"), o.optDouble("quantity", 0.0), o.optString("unit", "واحد"), o.optString("note"), o.optString("priority", "معمولی"), o.optLong("sourceProductId", 0L), o.optBoolean("done", false))) }
            val drafts = array("productNameDrafts")
            for (i in 0 until drafts.length()) {
                val draft = drafts.optString(i).trim()
                if (draft.isNotBlank() && productNameDrafts.none { normalizeSearch(it) == normalizeSearch(draft) }) productNameDrafts.add(draft)
            }
        } catch (_: Exception) { toast("بخشی از اطلاعات ذخیره‌شده قابل خواندن نبود") }
    }

    private fun restoreBackupFromUri(uri: Uri) {
        try {
            val backupText = contentResolver.openInputStream(uri)
                ?.bufferedReader(Charsets.UTF_8)
                ?.use { it.readText() }
                ?: throw Exception("فایل قابل خواندن نیست")

            val backup = JSONObject(backupText)
            if (backup.optInt("backupVersion", -1) != 2) {
                throw Exception("نسخه فایل پشتیبان پشتیبانی نمی‌شود")
            }

            val backupPreferences = backup.optJSONObject("preferences")
                ?: throw Exception("بخش اطلاعات پشتیبان پیدا نشد")
            val restoredData = backupPreferences.optString(DATA_KEY, "")
            if (restoredData.isBlank()) {
                throw Exception("اطلاعات مالی داخل فایل وجود ندارد")
            }

            val dataObject = JSONObject(restoredData)
            val requiredArrays = listOf("capitals", "suppliers", "products", "purchases", "creditSales")
            requiredArrays.forEach { key ->
                if (dataObject.opt(key) !is JSONArray) {
                    throw Exception("ساختار اطلاعات ناقص است: $key")
                }
            }

            // تاریخ فقط برای نمایش است؛ محتویات مالی پیش از تأیید تغییر نمی‌کند.
            val backupDate = backup.optString("createdAt", "نامشخص")
            AlertDialog.Builder(this)
                .setTitle("تأیید بازیابی اطلاعات")
                .setMessage(
                    "تاریخ فایل پشتیبان: $backupDate\n\n" +
                    "اطلاعات مالی فعلی با اطلاعات این فایل جایگزین می‌شود.\n\n" +
                    "ابتدا یک نسخه اضطراری از اطلاعات فعلی ذخیره خواهد شد.\n\n" +
                    "آیا مطمئن هستی؟"
                )
                .setPositiveButton("بله، بازیابی شود") { _, _ ->
                    performRestore(restoredData)
                }
                .setNegativeButton("انصراف", null)
                .show()
        } catch (e: Exception) {
            toast("فایل پشتیبان معتبر نیست: ${e.message ?: "خطای ناشناخته"}")
        }
    }

    private fun performRestore(restoredData: String) {
        try {
            // قبل از تغییر، کل اطلاعات فعلی برنامه در فایل خصوصی و مستقل ذخیره می‌شود.
            val currentData = prefs.getString(DATA_KEY, "{}") ?: "{}"
            val emergency = JSONObject()
                .put("backupVersion", 1)
                .put("createdAt", SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date()))
                .put("data", currentData)

            openFileOutput("karimeh_before_restore.json", MODE_PRIVATE).use { output ->
                output.write(emergency.toString(2).toByteArray(Charsets.UTF_8))
                output.flush()
            }

            val saved = prefs.edit().putString(DATA_KEY, restoredData).commit()
            if (!saved) throw Exception("ذخیره اطلاعات بازیابی‌شده ناموفق بود")

            AlertDialog.Builder(this)
                .setTitle("بازیابی موفق")
                .setMessage(
                    "اطلاعات با موفقیت بازیابی شد.\n\n" +
                    "نسخه اضطراری اطلاعات قبلی نیز در حافظه خصوصی برنامه نگهداری شده است.\n\n" +
                    "برای نمایش اطلاعات جدید، برنامه دوباره بارگذاری می‌شود."
                )
                .setCancelable(false)
                .setPositiveButton("بارگذاری مجدد") { _, _ ->
                    val restart = Intent(this, MainActivity::class.java)
                    startActivity(restart)
                    finish()
                }
                .show()
        } catch (e: Exception) {
            toast("بازیابی انجام نشد: ${e.message ?: "خطای ناشناخته"}")
        }
    }

    private fun startPdfExport() {
        pendingPdfText = buildReportText()
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type = "application/pdf"; putExtra(Intent.EXTRA_TITLE, "گزارش-مالی-کریمه-${today().replace('/', '-')}.pdf") }
        startActivityForResult(intent, createPdfRequest)
    }

    private fun buildReportText(): String = buildString {
        append("دفتر مالی کریمه\nگزارش مالی فروشگاه\nتاریخ: ${today()}\n\n")
        append("خلاصه مالی\nموجودی نقدی: ${money(cashBalance())} تومان\nبدهی تأمین‌کنندگان: ${money(totalSupplierDebt())} تومان\nطلب مشتریان: ${money(totalReceivable())} تومان\nمجموع سایر هزینه‌ها: ${money(otherExpenses.sumOf { it.amount })} تومان\n\n")
        append("سوابق سایر هزینه‌ها\n")
        if (otherExpenses.isEmpty()) append("هزینه‌ای ثبت نشده است\n")
        otherExpenses.sortedBy { it.id }.forEach { append("${it.date} | ${it.title} | ${money(it.amount)} تومان | ${it.note}\n") }
        append("\nحساب تأمین‌کنندگان\n")
        suppliers.forEach { append("${it.name}: مانده ${money(supplierBalance(it.id))} تومان\n") }
        if (supplierBalanceAdjustments.isNotEmpty()) { append("\nسوابق اصلاح مانده بدهی تأمین‌کنندگان\n"); supplierBalanceAdjustments.sortedBy { it.id }.forEach { a -> append("${a.date} | ${suppliers.firstOrNull { it.id == a.supplierId }?.name ?: "تأمین‌کننده"} | ${if (a.amount > 0L) "افزایش" else "کاهش"} ${money(kotlin.math.abs(a.amount))} تومان | ${a.note}\n") } }
        append("\nموجودی کالاها\n")
        products.forEach { p -> append("${p.name}: ${qty(stockOf(p.id))} ${p.unit}\n") }
        append("\nکاهش‌های دستی موجودی\n")
        stockAdjustments.forEach { a -> append("${a.date} | ${products.firstOrNull { it.id == a.productId }?.name ?: "کالا"} | ${qty(a.quantity)} | ${a.note}\n") }
        append("\nسوابق خرید و قیمت‌ها\n")
        purchases.sortedBy { it.id }.forEach { append("${it.date} | ${it.supplierName} | ${it.productName} | ${qty(it.qty)} | خرید واحد ${money(it.purchasePrice)} | فروش واحد ${money(it.salePrice)} | کل ${money(it.total)} | نقدی ${money(it.cashPaid)} | نسیه ${money(it.debt)} تومان\n") }
        append("\nطلب مشتریان\n")
        creditSales.forEach { append("${it.date} | ${it.customer} | ${it.productName} | کل ${money(it.total)} | مانده ${money(saleBalance(it.id))} تومان\n") }
        append("\nآورده‌ها\n")
        capitals.forEach { append("${it.date} | ${money(it.amount)} تومان | ${it.note}\n") }
    }

    private fun writePdf(output: java.io.OutputStream, report: String) {
        val pdf = PdfDocument(); val lines = report.lines(); val perPage = 30; val pageWidth = 595; val pageHeight = 842
        var pageNumber = 1
        lines.chunked(perPage).forEach { chunk ->
            val info = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber++).create()
            val page = pdf.startPage(info)
            val tv = TextView(this).apply {
                text = chunk.joinToString("\n"); textSize = 13f; setTextColor(Color.BLACK); gravity = Gravity.RIGHT or Gravity.TOP
                textDirection = View.TEXT_DIRECTION_RTL; setPadding(0, 0, 0, 0); setLineSpacing(7f, 1.0f)
                typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            }
            val width = pageWidth - 70; val height = pageHeight - 70
            tv.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.AT_MOST))
            tv.layout(0, 0, width, tv.measuredHeight)
            page.canvas.save(); page.canvas.translate(35f, 35f); tv.draw(page.canvas); page.canvas.restore()
            pdf.finishPage(page)
        }
        pdf.writeTo(output); pdf.close()
    }

    private fun showForm(title: String, view: View, submit: () -> Unit) {
        val scrollView = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = true
            descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
            addView(view)
        }
        AlertDialog.Builder(this).setTitle(title).setView(scrollView).setPositiveButton("ثبت", null).setNegativeButton("انصراف", null).create().also { dialog ->
            dialog.setOnShowListener {
                dialog.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { keepFormOpen = false; submit(); if (!keepFormOpen) dialog.dismiss() }
            }
            dialog.show()
            dialog.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
    }
    private fun invalid(message: String) { keepFormOpen = true; AlertDialog.Builder(this).setMessage(message).setPositiveButton("متوجه شدم", null).show() }
    private fun formBox() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), dp(4)); layoutDirection = View.LAYOUT_DIRECTION_RTL }
    // پیشنهاد نام کالا از نام‌های قبلی، کالاهای موجود، خریدها و اقلام موردنیاز.
    // هر نام تایپ‌شده فوراً ذخیره می‌شود؛ حتی اگر فرم لغو شود.
    private fun productNameInput(): AutoCompleteTextView = AutoCompleteTextView(this).apply {
        hint = "نام کالا"
        textSize = 19f
        setTextColor(INK)
        setHintTextColor(0xFF858B86.toInt())
        gravity = Gravity.RIGHT
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
        threshold = 1
        val names = mutableListOf<String>()
        val suggestionAdapter = ArrayAdapter<String>(
            this@MainActivity, android.R.layout.simple_dropdown_item_1line, names
        )
        setAdapter(suggestionAdapter)
        fun refreshSuggestions() {
            names.clear()
            val allNames = productNameDrafts + products.map { it.name } +
                purchases.map { it.productName } + needItems.map { it.name }
            allNames.filter { it.isNotBlank() }
                .distinctBy { normalizeSearch(it) }
                .forEach { names.add(it) }
            suggestionAdapter.notifyDataSetChanged()
        }
        refreshSuggestions()
        var draftBeingTyped: String? = null
        addTextChangedListener(simpleWatcher {
            val typed = text.toString().trim()
            val previousDraft = draftBeingTyped
            if (typed.isBlank()) {
                if (previousDraft != null) {
                    productNameDrafts.removeAll { normalizeSearch(it) == normalizeSearch(previousDraft) }
                    draftBeingTyped = null
                    saveData()
                }
            } else if (previousDraft != null) {
                val draftIndex = productNameDrafts.indexOfFirst { normalizeSearch(it) == normalizeSearch(previousDraft) }
                if (draftIndex >= 0) {
                    productNameDrafts[draftIndex] = typed
                    draftBeingTyped = typed
                    saveData()
                } else if (productNameDrafts.none { normalizeSearch(it) == normalizeSearch(typed) }) {
                    productNameDrafts.add(typed)
                    draftBeingTyped = typed
                    saveData()
                }
            } else if (productNameDrafts.none { normalizeSearch(it) == normalizeSearch(typed) }) {
                productNameDrafts.add(typed)
                draftBeingTyped = typed
                saveData()
            }
            refreshSuggestions()
        })
        setOnClickListener { if (suggestionAdapter.count > 0) showDropDown() }
        layoutParams = LinearLayout.LayoutParams(-1, dp(52)).apply { bottomMargin = dp(7) }
    }

    private fun normalizeSearch(value: String): String = value.trim()
        .replace(Regex("\\s+"), " ")
        .replace('ي', 'ی').replace('ك', 'ک').lowercase(Locale.ROOT)

    // پیشنهاد نام مشتریان ثبت‌شده قبلی هنگام تایپ در فروش نسیه
    private fun customerInput(hintText: String): AutoCompleteTextView = AutoCompleteTextView(this).apply {
        hint = hintText
        textSize = 19f
        setTextColor(INK)
        setHintTextColor(0xFF858B86.toInt())
        gravity = Gravity.RIGHT
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
        threshold = 1
        val savedNames = creditSales.asReversed().map { it.customer.trim() }
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase(Locale.ROOT) }
        setAdapter(ArrayAdapter(this@MainActivity, android.R.layout.simple_dropdown_item_1line, savedNames))
        setOnClickListener { if (adapter != null && adapter.count > 0) showDropDown() }
        layoutParams = LinearLayout.LayoutParams(-1, dp(52)).apply { bottomMargin = dp(7) }
    }
    private fun input(hintText: String, number: Boolean = false, decimal: Boolean = false): EditText = EditText(this).apply {
        hint = hintText; textSize = 19f; setTextColor(INK); setHintTextColor(0xFF858B86.toInt()); gravity = Gravity.RIGHT
        inputType = when { decimal -> InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL; number -> InputType.TYPE_CLASS_NUMBER; else -> InputType.TYPE_CLASS_TEXT }
        layoutParams = LinearLayout.LayoutParams(-1, dp(52)).apply { bottomMargin = dp(7) }
    }
    private fun adapter(values: List<String>) = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, values)
    private fun action(title: String, click: () -> Unit) {
        val b = TextView(this).apply {
            text = title; gravity = Gravity.CENTER_VERTICAL or Gravity.RIGHT; textSize = 18f; typeface = Typeface.DEFAULT_BOLD; setTextColor(GREEN)
            setPadding(dp(15), dp(13), dp(15), dp(13)); background = rounded(Color.WHITE, 15, 0xFFE4DFD3.toInt()); isClickable = true; setOnClickListener { click() }
        }
        content.addView(b, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
    }
    private fun card(title: String, value: String, detail: String = "") {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(15), dp(12), dp(15), dp(12)); background = rounded(Color.WHITE, 17, 0xFFE8E2D6.toInt()) }
        box.addView(text(title, 18, 0xFF6F786F.toInt(), true)); box.addView(text(value, 22, GREEN, true))
        if (detail.isNotBlank()) box.addView(text(detail, 16, 0xFF606960.toInt()))
        content.addView(box, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(9) })
    }
    private fun section(s: String) { content.addView(text(s, 22, GREEN, true).apply { setPadding(0, dp(8), 0, dp(8)) }) }
    private fun smallNote(s: String) { content.addView(text(s, 16, 0xFF626B64.toInt()).apply { setPadding(dp(3), dp(5), dp(3), dp(9)) }) }
    private fun empty(s: String) { content.addView(text(s, 17, 0xFF7B817C.toInt()).apply { setPadding(dp(4), dp(10), dp(4), dp(14)) }) }
    private fun text(s: String, size: Int, color: Int, bold: Boolean = false) = TextView(this).apply { text = s; textSize = size.toFloat(); setTextColor(color); gravity = Gravity.RIGHT; typeface = Typeface.create("sans-serif", if (bold) Typeface.BOLD else Typeface.NORMAL); layoutDirection = View.LAYOUT_DIRECTION_RTL }
    private fun rounded(color: Int, radius: Int, stroke: Int) = GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat(); setStroke(dp(1), stroke) }
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
    private fun id() = System.currentTimeMillis() * 1000 + (0..999).random()
    private fun today() = Jalali.today().format()
    private fun qty(v: Double) = String.format(Locale("fa", "IR"), "%.3f", v).trimEnd('۰', '0').trimEnd('٫', '.')
    private fun moneyDigits(v: Long): String = String.format(Locale("fa", "IR"), "%,d", v)
    private fun money(v: Long): String {
        val digits = moneyDigits(v)
        return "$digits تومان\nبه حروف: ${numberToPersianWords(v)} تومان"
    }
    private fun simpleWatcher(onChange: () -> Unit) = object : android.text.TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { onChange() }
        override fun afterTextChanged(s: android.text.Editable?) {}
    }
    private fun moneyWithWords(v: Long) = money(v)
    private fun addLiveWords(parent: LinearLayout, edit: EditText) {
        val words = text("به حروف: صفر تومان", 15, INK)
        parent.addView(words)
        edit.addTextChangedListener(simpleWatcher {
            words.text = "به حروف: ${numberToPersianWords(parseMoney(edit.text.toString()))} تومان"
        })
    }
    private fun numberToPersianWords(number: Long): String {
        if (number == 0L) return "صفر"
        if (number < 0L) return "منفی ${numberToPersianWords(-number)}"
        val units = arrayOf("", "یک", "دو", "سه", "چهار", "پنج", "شش", "هفت", "هشت", "نه")
        val teens = arrayOf("ده", "یازده", "دوازده", "سیزده", "چهارده", "پانزده", "شانزده", "هفده", "هجده", "نوزده")
        val tens = arrayOf("", "", "بیست", "سی", "چهل", "پنجاه", "شصت", "هفتاد", "هشتاد", "نود")
        val hundreds = arrayOf("", "صد", "دویست", "سیصد", "چهارصد", "پانصد", "ششصد", "هفتصد", "هشتصد", "نهصد")
        fun under1000(n: Int): String {
            val parts = mutableListOf<String>()
            if (n >= 100) parts.add(hundreds[n / 100])
            val r = n % 100
            if (r in 10..19) parts.add(teens[r - 10]) else { if (r >= 20) parts.add(tens[r / 10]); if (r % 10 > 0) parts.add(units[r % 10]) }
            return parts.joinToString(" و ")
        }
        val scales = arrayOf("", "هزار", "میلیون", "میلیارد", "تریلیون")
        var value = number; var scale = 0; val parts = mutableListOf<String>()
        while (value > 0 && scale < scales.size) { val chunk = (value % 1000).toInt(); if (chunk > 0) { val w = under1000(chunk); parts.add(if (scales[scale].isEmpty()) w else "$w ${scales[scale]}") }; value /= 1000; scale++ }
        return parts.asReversed().joinToString(" و ")
    }
    private fun parseMoney(s: String): Long = s.faDigits().replace(",", "").replace("٬", "").replace(" ", "").toLongOrNull() ?: 0L
    private fun parseDouble(s: String): Double = s.faDigits().replace("٫", ".").replace(",", ".").toDoubleOrNull() ?: 0.0
    private fun String.faDigits(): String { val p = "۰۱۲۳۴۵۶۷۸۹"; val a = "٠١٢٣٤٥٦٧٨٩"; return map { c -> when { p.indexOf(c) >= 0 -> ('0'.code + p.indexOf(c)).toChar(); a.indexOf(c) >= 0 -> ('0'.code + a.indexOf(c)).toChar(); else -> c } }.joinToString("") }
}

object Jalali {
    data class Date(val year: Int, val month: Int, val day: Int) { fun format() = String.format(Locale.US, "%04d/%02d/%02d", year, month, day) }
    fun today(): Date { val c = java.util.Calendar.getInstance(); return fromGregorian(c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH) + 1, c.get(java.util.Calendar.DAY_OF_MONTH)) }
    fun fromGregorian(gy: Int, gm: Int, gd: Int): Date {
        val jdn = gregorianToJdn(gy, gm, gd) - 1; var jy = gy - 621
        while (jalaliToJdn(jy + 1, 1, 1) <= jdn) jy++
        while (jalaliToJdn(jy, 1, 1) > jdn) jy--
        val doy = jdn - jalaliToJdn(jy, 1, 1)
        val jm = if (doy < 186) doy / 31 + 1 else (doy - 186) / 30 + 7
        val jd = if (doy < 186) doy % 31 + 1 else (doy - 186) % 30 + 1
        return Date(jy, jm, jd)
    }
    private fun jalaliToJdn(jy: Int, jm: Int, jd: Int): Int {
        val gy = jy + 621; val march = 20 + jalaliLeap(jy); val days = if (jm <= 7) (jm - 1) * 31 else 186 + (jm - 7) * 30
        return gregorianToJdn(gy, 3, march) + days + jd - 1
    }
    private fun jalaliLeap(jy: Int): Int {
        val breaks = intArrayOf(-61,9,38,199,426,686,756,818,1111,1181,1210,1635,2060,2097,2192,2262,2324,2394,2456,3178)
        var jp = breaks[0]; var jump = 0
        for (i in 1 until breaks.size) { val jm = breaks[i]; jump = jm - jp; if (jy < jm) break; jp = jm }
        var n = jy - jp; if (jump - n < 6) n = n - jump + ((jump + 4) / 33) * 33
        var leap = (((n + 1) % 33) - 1) % 4; if (leap == -1) leap = 4
        return if (leap == 0) 1 else 0
    }
    private fun gregorianToJdn(year: Int, month: Int, day: Int): Int {
        val a = (14 - month) / 12; val y = year + 4800 - a; val m = month + 12 * a - 3
        return day + (153 * m + 2) / 5 + 365 * y + y / 4 - y / 100 + y / 400 - 32045
    }
}
