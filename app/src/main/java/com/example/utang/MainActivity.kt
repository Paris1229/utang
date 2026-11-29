package com.example.utang

import android.app.Activity
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.pdf.PdfDocument
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.DatePicker
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

private data class DebtPayment(
    val id: String,
    val amountCents: Long,
    val paidDate: String
)

private data class Debt(
    val id: String,
    val name: String,
    val principalCents: Long,
    val annualRateBps: Int,
    val interestType: String,
    val frequency: String,
    val installmentCents: Long,
    val termMonths: Int? = null,
    val startDate: String,
    val payments: List<DebtPayment>
)

private data class PaymentRow(
    val date: String,
    val amountCents: Long,
    val interestCents: Long,
    val principalCents: Long,
    val balanceCents: Long,
    val isProjected: Boolean
)

private data class DebtState(
    val principalCents: Long,
    val interestCents: Long,
    val balanceCents: Long,
    val lastPaymentDate: String,
    val historyRows: List<PaymentRow>
)

class MainActivity : Activity() {
    private val debts = mutableListOf<Debt>()
    private lateinit var preferences: SharedPreferences
    private lateinit var nameInput: EditText
    private lateinit var amountInput: EditText
    private lateinit var rateInput: EditText
    private lateinit var installmentInput: EditText
    private lateinit var termInput: EditText
    private lateinit var installmentLabel: TextView
    private lateinit var termLabel: TextView
    private lateinit var simpleChoice: TextView
    private lateinit var compoundChoice: TextView
    private lateinit var monthlyChoice: TextView
    private lateinit var fortnightChoice: TextView
    private lateinit var paymentAmountChoice: TextView
    private lateinit var repaymentTermChoice: TextView
    private var selectedInterestType = INTEREST_SIMPLE
    private var selectedFrequency = FREQUENCY_MONTHLY
    private var isTermMode = false
    private var nightMode = false
    private var currentScreen = SCREEN_HOME
    private var editingDebtId: String? = null
    private var pendingPdfDebtId: String? = null

    private external fun nativeTotalCents(amounts: LongArray): Long

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        preferences = getSharedPreferences(PREFERENCES_NAME, MODE_PRIVATE)
        nightMode = preferences.getBoolean(NIGHT_MODE_KEY, false)
        applySystemBarColors()
        debts.addAll(loadDebts())
        showScreen(SCREEN_HOME)
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode == CREATE_PDF_REQUEST && resultCode == RESULT_OK) {
            val uri = data?.data
            val debtId = pendingPdfDebtId
            pendingPdfDebtId = null
            if (uri != null && debtId != null) {
                val debt = debts.firstOrNull { it.id == debtId }
                if (debt != null) {
                    val state = calculateDebtState(debt, todayIso())
                    val projected = state?.let { buildProjectedRows(debt, it, todayIso()) }
                    if (state != null) {
                        writeDebtPdf(uri, debt, state, projected)
                        return
                    }
                }
                Toast.makeText(this, "Unable to create the PDF.", Toast.LENGTH_LONG).show()
                return
            }
        }
        super.onActivityResult(requestCode, resultCode, data)
    }

    private val pageBackgroundColor: Int
        get() = if (nightMode) 0xFF101715.toInt() else 0xFFF4F7F6.toInt()
    private val cardColor: Int
        get() = if (nightMode) 0xFF1C2926.toInt() else Color.WHITE
    private val secondarySurfaceColor: Int
        get() = if (nightMode) 0xFF24332F.toInt() else 0xFFF7F9F8.toInt()
    private val outlineColor: Int
        get() = if (nightMode) 0xFF344640.toInt() else 0xFFE7EDEB.toInt()
    private val primaryTextColor: Int
        get() = if (nightMode) 0xFFEAF2EF.toInt() else 0xFF1D2D2A.toInt()
    private val mutedTextColor: Int
        get() = if (nightMode) 0xFFA3B4AF.toInt() else 0xFF71817D.toInt()
    private val summaryCardColor: Int
        get() = if (nightMode) 0xFF132421.toInt() else 0xFF173B39.toInt()
    private val accentColor: Int
        get() = if (nightMode) 0xFF59C8B5.toInt() else 0xFF167C70.toInt()
    private val accentSurfaceColor: Int
        get() = if (nightMode) 0xFF173B35.toInt() else 0xFFE8F4F1.toInt()
    private val dividerColor: Int
        get() = if (nightMode) 0xFF344640.toInt() else 0xFFE9EFED.toInt()
    private val errorColor: Int
        get() = if (nightMode) 0xFFFF8A80.toInt() else 0xFFB34343.toInt()

    private val PAGE_BACKGROUND: Int get() = pageBackgroundColor
    private val PRIMARY_TEXT: Int get() = primaryTextColor
    private val MUTED_TEXT: Int get() = mutedTextColor
    private val NAVY: Int get() = summaryCardColor
    private val TEAL: Int get() = accentColor
    private val TEAL_LIGHT: Int get() = accentSurfaceColor
    private val ERROR_TEXT: Int get() = errorColor
    private val DIVIDER: Int get() = dividerColor
    private val CARD_BACKGROUND: Int get() = cardColor
    private val SURFACE_SECONDARY: Int get() = secondarySurfaceColor
    private val OUTLINE: Int get() = outlineColor

    private fun applySystemBarColors() {
        window.statusBarColor = pageBackgroundColor
        window.navigationBarColor = pageBackgroundColor
        window.decorView.systemUiVisibility = if (nightMode) {
            0
        } else {
            var flags = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                flags = flags or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            }
            flags
        }
    }

    private fun setNightMode(enabled: Boolean) {
        nightMode = enabled
        preferences.edit().putBoolean(NIGHT_MODE_KEY, enabled).apply()
        applySystemBarColors()
        showScreen(currentScreen)
    }

    @Suppress("DEPRECATION")
    @Deprecated("Use the app's screen navigation.")
    override fun onBackPressed() {
        when (currentScreen) {
            SCREEN_DETAILS -> showScreen(SCREEN_PEOPLE)
            SCREEN_ADD -> {
                val debtId = editingDebtId
                if (debtId != null) showDebtDetails(debtId) else showScreen(SCREEN_HOME)
            }
            SCREEN_PEOPLE -> showScreen(SCREEN_HOME)
            else -> super.onBackPressed()
        }
    }

    private fun calculateInstallmentForTerm(
        principalCents: Long,
        annualRateBps: Int,
        interestType: String,
        frequency: String,
        termMonths: Int,
        startDate: String
    ): Long? {
        val endDate = dateAfterMonths(startDate, termMonths) ?: return null
        var low = 1L
        var high = MAX_AMOUNT_CENTS
        if (!isPaidOffWithinTerm(
                high,
                principalCents,
                annualRateBps,
                interestType,
                frequency,
                startDate,
                endDate
            )
        ) {
            return null
        }

        while (low < high) {
            val candidate = low + (high - low) / 2
            if (isPaidOffWithinTerm(
                    candidate,
                    principalCents,
                    annualRateBps,
                    interestType,
                    frequency,
                    startDate,
                    endDate
                )
            ) {
                high = candidate
            } else {
                low = candidate + 1
            }
        }
        return low
    }

    private fun isPaidOffWithinTerm(
        installmentCents: Long,
        principalCents: Long,
        annualRateBps: Int,
        interestType: String,
        frequency: String,
        startDate: String,
        endDate: String
    ): Boolean {
        val endMillis = dateMillis(endDate) ?: return false
        var principal = principalCents
        var accruedInterest = 0L
        var previousDate = startDate

        repeat(MAX_PROJECTION_PERIODS) {
            val dueDate = nextDueDate(previousDate, frequency) ?: return false
            val dueMillis = dateMillis(dueDate) ?: return false
            if (dueMillis > endMillis) return false
            val previousMillis = dateMillis(previousDate) ?: return false
            val days = (dueMillis - previousMillis) / MILLIS_PER_DAY
            val newInterest = calculateInterest(
                principal,
                accruedInterest,
                annualRateBps,
                interestType,
                frequency,
                days
            ) ?: return false
            accruedInterest = safeAdd(accruedInterest, newInterest) ?: return false
            val amountOwed = safeAdd(principal, accruedInterest) ?: return false
            val payment = minOf(installmentCents, amountOwed)
            val interestPaid = minOf(payment, accruedInterest)
            accruedInterest -= interestPaid
            principal -= payment - interestPaid
            if (principal == 0L && accruedInterest == 0L) return true
            previousDate = dueDate
        }
        return false
    }

    private fun showScreen(screen: String, debtId: String? = null) {
        currentScreen = screen
        editingDebtId = if (screen == SCREEN_ADD) debtId else null
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(24), dp(24), dp(24))
        }
        when (screen) {
            SCREEN_HOME -> createHomeScreen(content)
            SCREEN_PEOPLE -> createPeopleScreen(content)
            SCREEN_ADD -> createAddDebtScreen(content, debtId)
            SCREEN_DETAILS -> {
                if (debtId == null || !createDebtDetailsScreen(content, debtId)) {
                    showScreen(SCREEN_PEOPLE)
                    return
                }
            }
        }

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(PAGE_BACKGROUND)
            addView(content)
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(PAGE_BACKGROUND)
            addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(createBottomNavigation(screen), LinearLayout.LayoutParams(-1, dp(64)))
        }
        setContentView(root)
    }

    private fun createHomeScreen(content: LinearLayout) {
        addPageHeader(content, "Home", "A clear view of your lending.")
        addNightModeControl(content)

        val total = calculateAggregateTotal(debts)
        val summaryCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(20))
            background = roundedBackground(NAVY, 20)
        }
        summaryCard.addView(label("TOTAL OUTSTANDING", 12, Color.rgb(190, 216, 212), bold = true))
        summaryCard.addView(
            label(total?.let { formatAmount(it) } ?: "Unavailable", 32, Color.WHITE, bold = true).apply {
                setPadding(0, dp(8), 0, dp(8))
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            }
        )
        summaryCard.addView(
            label(
                "Across ${debts.size} ${if (debts.size == 1) "person" else "people"}",
                14,
                Color.rgb(214, 231, 228)
            )
        )
        content.addView(summaryCard, verticalParams(bottom = 24))

        content.addView(label("What would you like to do?", 18, PRIMARY_TEXT, bold = true), verticalParams(bottom = 12))
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(8))
            background = roundedBackground(CARD_BACKGROUND, 18)
        }
        actions.addView(
            actionButton("View people and balances", "Open repayment tables for each person") {
                showScreen(SCREEN_PEOPLE)
            },
            verticalParams(bottom = 8)
        )
        actions.addView(
            actionButton("Add a debt", "Set an interest rate and payment plan", primary = true) {
                showScreen(SCREEN_ADD)
            }
        )
        content.addView(actions)

        if (debts.isEmpty()) {
            content.addView(
                label(
                    "Your debt tracker is ready. Add a person to create your first repayment plan.",
                    14,
                    MUTED_TEXT
                ).apply {
                    setPadding(dp(4), dp(20), dp(4), 0)
                }
            )
        }

    }

    private fun addNightModeControl(content: LinearLayout) {
        val control = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(12), dp(12), dp(12))
            background = roundedBackground(CARD_BACKGROUND, 16, OUTLINE)
        }
        val labels = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        labels.addView(label("Night mode", 15, PRIMARY_TEXT, bold = true))
        labels.addView(
            label("Use a darker appearance", 12, MUTED_TEXT).apply {
                setPadding(0, dp(3), 0, 0)
            }
        )
        control.addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
        control.addView(
            Switch(this).apply {
                contentDescription = "Night mode"
                thumbTintList = ColorStateList.valueOf(TEAL)
                trackTintList = ColorStateList.valueOf(TEAL_LIGHT)
                isChecked = nightMode
                setOnCheckedChangeListener { _, enabled ->
                    if (enabled != nightMode) setNightMode(enabled)
                }
            }
        )
        content.addView(control, verticalParams(bottom = 16))
    }

    private fun createPeopleScreen(content: LinearLayout) {
        addPageHeader(content, "People", "Balances, interest, and payment history.")

        val sectionHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        sectionHeader.addView(
            label("Your debtors", 20, PRIMARY_TEXT, bold = true),
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        sectionHeader.addView(
            label("${debts.size} ${if (debts.size == 1) "person" else "people"}", 13, MUTED_TEXT)
        )
        content.addView(sectionHeader, verticalParams(bottom = 12))

        val table = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBackground(CARD_BACKGROUND, 16)
            clipToOutline = true
        }
        val tableHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(14), dp(8), dp(14))
            setBackgroundColor(SURFACE_SECONDARY)
        }
        tableHeader.addView(label("PERSON", 11, MUTED_TEXT, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
        tableHeader.addView(
            label("BALANCE", 11, MUTED_TEXT, bold = true).apply {
                gravity = Gravity.END
            },
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        tableHeader.addView(View(this), LinearLayout.LayoutParams(dp(44), 1))
        table.addView(tableHeader)

        if (debts.isEmpty()) {
            val empty = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(20), dp(28), dp(20), dp(28))
            }
            empty.addView(label("No debts yet", 16, PRIMARY_TEXT, bold = true).apply {
                gravity = Gravity.CENTER
            })
            empty.addView(
                label("Add a person, interest rate, and repayment plan to get started.", 13, MUTED_TEXT).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, dp(6), 0, 0)
                }
            )
            table.addView(empty)
        } else {
            debts.forEachIndexed { index, debt ->
                val state = calculateDebtState(debt, todayIso())
                if (state == null) {
                    Toast.makeText(this, "Unable to calculate ${debt.name}'s balance.", Toast.LENGTH_LONG).show()
                    return@forEachIndexed
                }
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(16), dp(8), dp(8), dp(8))
                    minimumHeight = dp(68)
                }
                val personInfo = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    isClickable = true
                    isFocusable = true
                    setOnClickListener { showDebtDetails(debt.id) }
                }
                personInfo.addView(label(debt.name, 15, PRIMARY_TEXT, bold = true))
                personInfo.addView(
                    label(
                        "${formatRate(debt.annualRateBps)} · ${frequencyLabel(debt.frequency)}",
                        12,
                        MUTED_TEXT
                    ).apply {
                        setPadding(0, dp(3), 0, 0)
                    }
                )
                row.addView(personInfo, LinearLayout.LayoutParams(0, -2, 1f))
                val balanceLabel = label(formatAmount(state.balanceCents), 14, PRIMARY_TEXT, bold = true).apply {
                    gravity = Gravity.END or Gravity.CENTER_VERTICAL
                    isClickable = true
                    isFocusable = true
                    setOnClickListener { showDebtDetails(debt.id) }
                }
                row.addView(balanceLabel, LinearLayout.LayoutParams(0, -2, 1f))
                val removeButton = TextView(this).apply {
                    text = "×"
                    textSize = 23f
                    gravity = Gravity.CENTER
                    setTextColor(MUTED_TEXT)
                    contentDescription = "Remove ${debt.name}"
                    setOnClickListener { removeDebt(debt) }
                }
                row.addView(removeButton, LinearLayout.LayoutParams(dp(44), dp(44)))
                table.addView(row)
                if (index < debts.lastIndex) {
                    table.addView(View(this).apply {
                        setBackgroundColor(DIVIDER)
                    }, LinearLayout.LayoutParams(-1, dp(1)).apply {
                        marginStart = dp(16)
                        marginEnd = dp(16)
                    })
                }
            }
        }
        content.addView(table, verticalParams(bottom = 16))
        content.addView(actionButton("Add another debt", "Create a new repayment plan", primary = true) {
            showScreen(SCREEN_ADD)
        })
    }

    private fun createAddDebtScreen(content: LinearLayout, debtId: String? = null) {
        val editingDebt = debtId?.let { id -> debts.firstOrNull { it.id == id } }
        if (debtId != null && editingDebt == null) {
            showScreen(SCREEN_PEOPLE)
            return
        }
        selectedInterestType = editingDebt?.interestType ?: INTEREST_SIMPLE
        selectedFrequency = editingDebt?.frequency ?: FREQUENCY_MONTHLY
        isTermMode = editingDebt?.termMonths != null
        addPageHeader(
            content,
            if (editingDebt == null) "Add a debt" else "Edit repayment plan",
            if (editingDebt == null) "Enter the amount and choose how it will be repaid."
            else "Payments are retained; changing terms recalculates the balance and history."
        )

        val formCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(18))
            background = roundedBackground(CARD_BACKGROUND, 18)
        }
        formCard.addView(label("Person", 15, PRIMARY_TEXT, bold = true))
        nameInput = textInput(
            "Person's name",
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
        ).apply { setText(editingDebt?.name.orEmpty()) }
        formCard.addView(nameInput, verticalParams(bottom = 16))

        formCard.addView(label("Principal and interest rate", 15, PRIMARY_TEXT, bold = true))
        val principalAndRate = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        amountInput = textInput(
            "Principal amount",
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        ).apply { editingDebt?.let { setText(centsInputValue(it.principalCents)) } }
        principalAndRate.addView(amountInput, LinearLayout.LayoutParams(0, dp(52), 1.15f))
        rateInput = textInput(
            "Annual rate %",
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        ).apply { editingDebt?.let { setText(rateInputValue(it.annualRateBps)) } }
        principalAndRate.addView(rateInput, LinearLayout.LayoutParams(0, dp(52), 0.85f).apply {
            marginStart = dp(8)
        })
        formCard.addView(principalAndRate, verticalParams(bottom = 18))

        formCard.addView(label("Interest method", 15, PRIMARY_TEXT, bold = true))
        val interestChoices = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(6), 0, dp(8))
        }
        simpleChoice = choice("Simple")
        compoundChoice = choice("Compound")
        simpleChoice.setOnClickListener {
            selectedInterestType = INTEREST_SIMPLE
            refreshChoices()
        }
        compoundChoice.setOnClickListener {
            selectedInterestType = INTEREST_COMPOUND
            refreshChoices()
        }
        interestChoices.addView(simpleChoice, LinearLayout.LayoutParams(0, dp(44), 1f))
        interestChoices.addView(compoundChoice, LinearLayout.LayoutParams(0, dp(44), 1f).apply {
            marginStart = dp(8)
        })
        formCard.addView(interestChoices)
        formCard.addView(
            label(
                "Rate is annual. Simple interest uses principal; compound interest uses the unpaid balance and follows your payment frequency.",
                12,
                MUTED_TEXT
            ).apply {
                setPadding(0, 0, 0, dp(18))
            }
        )

        formCard.addView(label("Choose what to set", 15, PRIMARY_TEXT, bold = true))
        val planChoices = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(6), 0, dp(10))
        }
        paymentAmountChoice = choice("Payment amount")
        repaymentTermChoice = choice("Repayment term")
        paymentAmountChoice.setOnClickListener {
            isTermMode = false
            refreshChoices()
        }
        repaymentTermChoice.setOnClickListener {
            isTermMode = true
            refreshChoices()
        }
        planChoices.addView(paymentAmountChoice, LinearLayout.LayoutParams(0, dp(44), 1f))
        planChoices.addView(repaymentTermChoice, LinearLayout.LayoutParams(0, dp(44), 1f).apply {
            marginStart = dp(8)
        })
        formCard.addView(planChoices, verticalParams(bottom = 8))

        installmentLabel = label("Amount per payment", 15, PRIMARY_TEXT, bold = true)
        formCard.addView(installmentLabel)
        installmentInput = textInput(
            "Amount paid each time",
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        ).apply {
            editingDebt?.let { setText(centsInputValue(it.installmentCents)) }
            imeOptions = EditorInfo.IME_ACTION_DONE
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_DONE) {
                    saveDebt(debtId)
                    true
                } else {
                    false
                }
            }
        }
        formCard.addView(installmentInput, verticalParams(bottom = 16))
        termLabel = label("Repayment period in months", 15, PRIMARY_TEXT, bold = true)
        formCard.addView(termLabel)
        termInput = textInput(
            "Number of months",
            InputType.TYPE_CLASS_NUMBER
        ).apply {
            editingDebt?.termMonths?.let { setText(it.toString()) }
            imeOptions = EditorInfo.IME_ACTION_DONE
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_DONE) {
                    saveDebt(debtId)
                    true
                } else {
                    false
                }
            }
        }
        formCard.addView(termInput, verticalParams(bottom = 16))

        formCard.addView(label("Payment frequency", 15, PRIMARY_TEXT, bold = true))
        val frequencyChoices = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(6), 0, dp(18))
        }
        monthlyChoice = choice("Monthly")
        fortnightChoice = choice("Every 15 days")
        monthlyChoice.setOnClickListener {
            selectedFrequency = FREQUENCY_MONTHLY
            refreshChoices()
        }
        fortnightChoice.setOnClickListener {
            selectedFrequency = FREQUENCY_FORTNIGHT
            refreshChoices()
        }
        frequencyChoices.addView(monthlyChoice, LinearLayout.LayoutParams(0, dp(44), 1f))
        frequencyChoices.addView(fortnightChoice, LinearLayout.LayoutParams(0, dp(44), 1f).apply {
            marginStart = dp(8)
        })
        formCard.addView(frequencyChoices)

        val addButton = primaryButton(
            if (editingDebt == null) "Save repayment plan" else "Save changes"
        ) { saveDebt(debtId) }
        formCard.addView(addButton, LinearLayout.LayoutParams(-1, dp(52)))
        updatePlanMode()
        refreshChoices()
        content.addView(formCard)
    }

    private fun addPageHeader(content: LinearLayout, title: String, subtitle: String) {
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(24))
        }
        val logo = ImageView(this).apply {
            setImageResource(R.drawable.utang_logo)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "Utang logo"
        }
        header.addView(logo, LinearLayout.LayoutParams(dp(56), dp(56)))
        val heading = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, 0)
        }
        heading.addView(label(title, 23, PRIMARY_TEXT, bold = true))
        heading.addView(
            label(subtitle, 13, MUTED_TEXT).apply {
                setPadding(0, dp(3), 0, 0)
            }
        )
        header.addView(heading)
        content.addView(header)
    }

    private fun createBottomNavigation(selectedScreen: String): LinearLayout {
        val navigation = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setBackgroundColor(CARD_BACKGROUND)
        }
        val selected = if (selectedScreen == SCREEN_DETAILS) SCREEN_PEOPLE else selectedScreen
        listOf(
            SCREEN_HOME to "Home",
            SCREEN_PEOPLE to "People",
            SCREEN_ADD to "Add debt"
        ).forEach { (screen, title) ->
            val item = label(title, 13, if (screen == selected) TEAL else MUTED_TEXT, bold = screen == selected).apply {
                gravity = Gravity.CENTER
                minimumHeight = dp(48)
                background = roundedBackground(
                    if (screen == selected) TEAL_LIGHT else Color.TRANSPARENT,
                    12
                )
                isClickable = true
                isFocusable = true
                setOnClickListener { showScreen(screen) }
            }
            navigation.addView(item, LinearLayout.LayoutParams(0, -1, 1f).apply {
                marginStart = dp(4)
                marginEnd = dp(4)
            })
        }
        return navigation
    }

    private fun actionButton(title: String, subtitle: String, primary: Boolean = false, action: () -> Unit): View {
        val button = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = roundedBackground(
                if (primary) TEAL_LIGHT else SURFACE_SECONDARY,
                12,
                if (primary) TEAL else OUTLINE
            )
            isClickable = true
            isFocusable = true
            setOnClickListener { action() }
        }
        button.addView(label(title, 15, if (primary) TEAL else PRIMARY_TEXT, bold = true))
        button.addView(
            label(subtitle, 12, MUTED_TEXT).apply {
                setPadding(0, dp(3), 0, 0)
            }
        )
        return button
    }

    private fun primaryButton(title: String, action: () -> Unit): Button {
        return Button(this).apply {
            text = title
            isAllCaps = false
            textSize = 15f
            setTextColor(Color.WHITE)
            background = roundedBackground(TEAL, 12)
            setOnClickListener { action() }
        }
    }

    private fun secondaryButton(title: String, action: () -> Unit): Button {
        return Button(this).apply {
            text = title
            isAllCaps = false
            textSize = 13f
            setTextColor(TEAL)
            setPadding(dp(4), 0, dp(4), 0)
            background = roundedBackground(TEAL_LIGHT, 12, OUTLINE)
            setOnClickListener { action() }
        }
    }

    private fun createDebtDetailsScreen(content: LinearLayout, debtId: String): Boolean {
        val debt = debts.firstOrNull { it.id == debtId } ?: return false
        val today = todayIso()
        val state = calculateDebtState(debt, today) ?: return false

        addPageHeader(content, debt.name, "Interest and repayment details.")
        val summaryCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(18))
            background = roundedBackground(NAVY, 18)
        }
        summaryCard.addView(label("CURRENT BALANCE", 12, Color.rgb(190, 216, 212), bold = true))
        summaryCard.addView(
            label(formatAmount(state.balanceCents), 29, Color.WHITE, bold = true).apply {
                setPadding(0, dp(6), 0, dp(8))
            }
        )
        summaryCard.addView(
            label(
                "${formatRate(debt.annualRateBps)} · ${debt.interestType.lowercase(Locale.ROOT)} interest",
                13,
                Color.rgb(214, 231, 228)
            )
        )
        summaryCard.addView(
            label(
                "${frequencyLabel(debt.frequency)} · ${formatAmount(debt.installmentCents)} per payment",
                13,
                Color.rgb(214, 231, 228)
            ).apply {
                setPadding(0, dp(4), 0, 0)
            }
        )
        debt.termMonths?.let { months ->
            summaryCard.addView(
                label("Calculated for a $months-month repayment term", 13, Color.rgb(214, 231, 228)).apply {
                    setPadding(0, dp(4), 0, 0)
                }
            )
        }
        content.addView(summaryCard, verticalParams(bottom = 16))
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = roundedBackground(CARD_BACKGROUND, 16, OUTLINE)
        }
        actions.addView(
            primaryButton("Record payment") { showRecordPayment(debt.id) },
            LinearLayout.LayoutParams(-1, dp(52))
        )
        val secondaryActions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        secondaryActions.addView(
            secondaryButton("Download PDF") { startPdfDownload(debt) },
            LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginEnd = dp(4) }
        )
        secondaryActions.addView(
            secondaryButton("Edit plan") { showScreen(SCREEN_ADD, debt.id) },
            LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginStart = dp(4) }
        )
        actions.addView(secondaryActions, LinearLayout.LayoutParams(-1, dp(48)).apply {
            topMargin = dp(8)
        })
        content.addView(actions, verticalParams(bottom = 0))

        content.addView(
            label("Payments received", 18, PRIMARY_TEXT, bold = true).apply {
                setPadding(0, dp(24), 0, dp(8))
            }
        )
        if (state.historyRows.isEmpty()) {
            content.addView(
                label("No payments recorded yet.", 13, MUTED_TEXT).apply {
                    setPadding(0, dp(4), 0, dp(12))
                }
            )
        } else {
            addPaymentTable(content, state.historyRows)
        }

        content.addView(
            label("Projected payments", 18, PRIMARY_TEXT, bold = true).apply {
                setPadding(0, dp(24), 0, dp(8))
            }
        )
        val projected = buildProjectedRows(debt, state, today)
        if (projected == null) {
            content.addView(
                label("The selected payment amount cannot pay off this debt. Review the plan.", 13, ERROR_TEXT)
            )
        } else if (projected.isEmpty()) {
            content.addView(label("This debt is paid off. Nice work!", 13, TEAL))
        } else {
            val shown = projected.take(MAX_VISIBLE_PROJECTIONS)
            addPaymentTable(content, shown)
            if (projected.size > shown.size) {
                content.addView(
                    label("Showing the next ${shown.size} of ${projected.size} projected payments.", 12, MUTED_TEXT)
                        .apply { setPadding(0, dp(6), 0, 0) }
                )
            }
            if (projected.size == MAX_PROJECTION_PERIODS &&
                (projected.lastOrNull()?.balanceCents ?: 0L) > 0L
            ) {
                content.addView(
                    label(
                        "The balance remains after ${projected.size} periods. Increase the payment to shorten the plan.",
                        12,
                        ERROR_TEXT
                    ).apply {
                        setPadding(0, dp(6), 0, 0)
                    }
                )
            }
        }
        return true
    }

    private fun saveDebt(editingDebtId: String? = null) {
        val editingDebt = editingDebtId?.let { id -> debts.firstOrNull { it.id == id } }
        if (editingDebtId != null && editingDebt == null) {
            Toast.makeText(this, "This debt no longer exists.", Toast.LENGTH_LONG).show()
            showScreen(SCREEN_PEOPLE)
            return
        }
        val name = nameInput.text.toString().trim()
        if (name.isEmpty()) {
            nameInput.error = "Enter a person's name"
            nameInput.requestFocus()
            return
        }

        val principalCents = parseAmountCents(amountInput.text.toString())
        if (principalCents == null || principalCents <= 0) {
            amountInput.error = "Enter an amount greater than 0 with up to 2 decimals"
            amountInput.requestFocus()
            return
        }

        val annualRateBps = parseRateBps(rateInput.text.toString())
        if (annualRateBps == null || annualRateBps > MAX_ANNUAL_RATE_BPS) {
            rateInput.error = "Enter an annual rate from 0 to 1000%, up to 2 decimals"
            rateInput.requestFocus()
            return
        }

        val termMonths = if (isTermMode) {
            termInput.text.toString().trim().toIntOrNull()
                ?.takeIf { it in 1..MAX_TERM_MONTHS }
                ?: run {
                    termInput.error = "Enter a repayment period from 1 to $MAX_TERM_MONTHS months"
                    termInput.requestFocus()
                    return
                }
        } else {
            null
        }
        val today = todayIso()
        val startDate = editingDebt?.startDate ?: today
        val rate = selectedInterestType
        val frequency = selectedFrequency
        val installmentCents = if (termMonths != null) {
            val amountToRepay = if (editingDebt == null) {
                principalCents
            } else {
                val draft = editingDebt.copy(
                    name = name,
                    principalCents = principalCents,
                    annualRateBps = annualRateBps,
                    interestType = rate,
                    frequency = frequency
                )
                calculateDebtState(draft, today)?.balanceCents ?: run {
                    amountInput.error = "These changes conflict with recorded payments"
                    amountInput.requestFocus()
                    return
                }
            }
            calculateInstallmentForTerm(
                amountToRepay,
                annualRateBps,
                rate,
                frequency,
                termMonths,
                if (editingDebt == null) startDate else today
            ) ?: run {
                termInput.error = "These terms cannot be repaid within the selected period"
                termInput.requestFocus()
                return
            }
        } else {
            parseAmountCents(installmentInput.text.toString())
                ?.takeIf { it > 0 }
                ?: run {
                    installmentInput.error = "Enter a payment amount greater than 0"
                    installmentInput.requestFocus()
                    return
                }
        }

        val updatedDebt = Debt(
            id = editingDebt?.id ?: UUID.randomUUID().toString(),
            name = name,
            principalCents = principalCents,
            annualRateBps = annualRateBps,
            interestType = rate,
            frequency = frequency,
            installmentCents = installmentCents,
            termMonths = termMonths,
            startDate = startDate,
            payments = editingDebt?.payments ?: emptyList()
        )
        if (calculateDebtState(updatedDebt, today) == null) {
            amountInput.error = "These changes conflict with recorded payments"
            amountInput.requestFocus()
            return
        }
        val proposedDebts = if (editingDebt == null) {
            debts + updatedDebt
        } else {
            debts.map { if (it.id == updatedDebt.id) updatedDebt else it }
        }
        val updatedTotal = calculateAggregateTotal(proposedDebts)
        if (updatedTotal == null) {
            (if (termMonths != null) termInput else installmentInput).error =
                "These terms produce a balance too large to calculate"
            return
        }

        val existingIndex = editingDebt?.let { debt -> debts.indexOfFirst { it.id == debt.id } } ?: -1
        if (existingIndex >= 0) {
            debts[existingIndex] = updatedDebt
        } else {
            debts.add(updatedDebt)
        }
        saveDebts()
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
            .hideSoftInputFromWindow(installmentInput.windowToken, 0)
        val confirmation = if (editingDebt != null) {
            "Repayment plan updated"
        } else if (termMonths != null) {
            "Debt added — ${formatAmount(installmentCents)} ${frequencyLabel(selectedFrequency).lowercase(Locale.ROOT)}"
        } else {
            "Debt added"
        }
        Toast.makeText(this, confirmation, Toast.LENGTH_LONG).show()
        if (editingDebt != null) {
            showDebtDetails(updatedDebt.id)
        } else {
            showScreen(SCREEN_PEOPLE)
        }
    }

    private fun refreshChoices() {
        styleChoice(simpleChoice, selectedInterestType == INTEREST_SIMPLE)
        styleChoice(compoundChoice, selectedInterestType == INTEREST_COMPOUND)
        styleChoice(monthlyChoice, selectedFrequency == FREQUENCY_MONTHLY)
        styleChoice(fortnightChoice, selectedFrequency == FREQUENCY_FORTNIGHT)
        styleChoice(paymentAmountChoice, !isTermMode)
        styleChoice(repaymentTermChoice, isTermMode)
        updatePlanMode()
    }

    private fun updatePlanMode() {
        installmentLabel.visibility = if (isTermMode) View.GONE else View.VISIBLE
        installmentInput.visibility = if (isTermMode) View.GONE else View.VISIBLE
        termLabel.visibility = if (isTermMode) View.VISIBLE else View.GONE
        termInput.visibility = if (isTermMode) View.VISIBLE else View.GONE
    }

    private fun styleChoice(view: TextView, selected: Boolean) {
        view.gravity = Gravity.CENTER
        view.textSize = 13f
        view.setTextColor(if (selected) TEAL else MUTED_TEXT)
        view.background = roundedBackground(
            if (selected) TEAL_LIGHT else SURFACE_SECONDARY,
            12,
            if (selected) TEAL else OUTLINE
        )
    }

    private fun removeDebt(debt: Debt) {
        AlertDialog.Builder(this)
            .setTitle("Remove ${debt.name}?")
            .setMessage("This will remove the debt and its payment history.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Remove") { _, _ ->
                debts.removeAll { it.id == debt.id }
                saveDebts()
                showScreen(SCREEN_PEOPLE)
            }
            .create()
            .also { dialog ->
                dialog.setOnShowListener { styleAlertDialog(dialog) }
                dialog.show()
            }
    }

    private fun calculateAggregateTotal(items: List<Debt>): Long? {
        val balances = LongArray(items.size)
        items.forEachIndexed { index, debt ->
            val state = calculateDebtState(debt, todayIso()) ?: return null
            balances[index] = state.balanceCents
        }
        val total = nativeTotalCents(balances)
        return if (total < 0) null else total
    }

    private fun calculateDebtState(debt: Debt, asOfDate: String): DebtState? {
        var principal = debt.principalCents
        var accruedInterest = 0L
        var lastDate = debt.startDate
        val historyRows = mutableListOf<PaymentRow>()
        val asOfMillis = dateMillis(asOfDate) ?: return null
        val orderedPayments = debt.payments.sortedBy { dateMillis(it.paidDate) ?: Long.MAX_VALUE }

        for (payment in orderedPayments) {
            val paymentMillis = dateMillis(payment.paidDate) ?: return null
            val previousMillis = dateMillis(lastDate) ?: return null
            if (paymentMillis < previousMillis || paymentMillis > asOfMillis) {
                return null
            }
            val days = (paymentMillis - previousMillis) / MILLIS_PER_DAY
            val newInterest = calculateInterest(
                principal,
                accruedInterest,
                debt.annualRateBps,
                debt.interestType,
                debt.frequency,
                days
            )
                ?: return null
            accruedInterest = safeAdd(accruedInterest, newInterest) ?: return null
            val amountOwed = safeAdd(principal, accruedInterest) ?: return null
            if (payment.amountCents <= 0 || payment.amountCents > amountOwed) {
                return null
            }
            val interestPaid = minOf(payment.amountCents, accruedInterest)
            val principalPaid = payment.amountCents - interestPaid
            accruedInterest -= interestPaid
            principal -= principalPaid
            val remaining = safeAdd(principal, accruedInterest) ?: return null
            historyRows.add(
                PaymentRow(
                    date = payment.paidDate,
                    amountCents = payment.amountCents,
                    interestCents = interestPaid,
                    principalCents = principalPaid,
                    balanceCents = remaining,
                    isProjected = false
                )
            )
            lastDate = payment.paidDate
        }

        val lastMillis = dateMillis(lastDate) ?: return null
        if (asOfMillis < lastMillis) {
            return null
        }
        val daysUntilToday = (asOfMillis - lastMillis) / MILLIS_PER_DAY
        val currentInterest = calculateInterest(
            principal,
            accruedInterest,
            debt.annualRateBps,
            debt.interestType,
            debt.frequency,
            daysUntilToday
        ) ?: return null
        accruedInterest = safeAdd(accruedInterest, currentInterest) ?: return null
        val balance = safeAdd(principal, accruedInterest) ?: return null
        return DebtState(principal, accruedInterest, balance, lastDate, historyRows)
    }

    private fun calculateInterest(
        principalCents: Long,
        accruedInterestCents: Long,
        annualRateBps: Int,
        interestType: String,
        frequency: String,
        days: Long
    ): Long? {
        if (days <= 0 || annualRateBps == 0) return 0
        val base = if (interestType == INTEREST_COMPOUND) {
            safeAdd(principalCents, accruedInterestCents) ?: return null
        } else {
            principalCents
        }
        if (base == 0L) return 0
        val annualRate = annualRateBps / 10_000.0
        val growth = if (interestType == INTEREST_COMPOUND) {
            val periodsPerYear = if (frequency == FREQUENCY_FORTNIGHT) {
                DAYS_PER_YEAR / FORTNIGHT_DAYS
            } else {
                12.0
            }
            Math.pow(1.0 + annualRate / periodsPerYear, days * periodsPerYear / DAYS_PER_YEAR) - 1.0
        } else {
            annualRate * days / DAYS_PER_YEAR
        }
        if (!growth.isFinite() || growth < 0) return null
        return try {
            BigDecimal.valueOf(base)
                .multiply(BigDecimal.valueOf(growth))
                .setScale(0, RoundingMode.HALF_UP)
                .longValueExact()
        } catch (_: ArithmeticException) {
            null
        }
    }

    private fun showDebtDetails(debtId: String) {
        if (debts.none { it.id == debtId }) return
        showScreen(SCREEN_DETAILS, debtId)
    }

    private fun startPdfDownload(debt: Debt) {
        pendingPdfDebtId = debt.id
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/pdf"
            putExtra(Intent.EXTRA_TITLE, "${pdfSafeName(debt.name)}-payment-record.pdf")
        }
        try {
            startActivityForResult(intent, CREATE_PDF_REQUEST)
        } catch (_: Exception) {
            pendingPdfDebtId = null
            Toast.makeText(this, "Unable to open the PDF save dialog.", Toast.LENGTH_LONG).show()
        }
    }

    private fun pdfSafeName(name: String): String {
        val safe = name.replace(Regex("[^A-Za-z0-9._-]+"), "-").trim('-')
        return safe.ifBlank { "debtee" }.take(80)
    }

    private fun writeDebtPdf(
        uri: android.net.Uri,
        debt: Debt,
        state: DebtState,
        projected: List<PaymentRow>?
    ) {
        val document = PdfDocument()
        val pageWidth = 595
        val pageHeight = 842
        val left = 30f
        val right = 565f
        var y = 48f
        var pageNumber = 1
        var page: PdfDocument.Page? = null
        var canvas: Canvas? = null

        val titlePaint = Paint().apply {
            isAntiAlias = true
            textSize = 18f
            isFakeBoldText = true
            color = Color.rgb(29, 45, 42)
        }
        val headingPaint = Paint().apply {
            isAntiAlias = true
            textSize = 12f
            isFakeBoldText = true
            color = Color.rgb(22, 124, 112)
        }
        val textPaint = Paint().apply {
            isAntiAlias = true
            textSize = 9f
            color = Color.rgb(29, 45, 42)
        }
        val mutedPaint = Paint().apply {
            isAntiAlias = true
            textSize = 8f
            color = Color.rgb(113, 129, 125)
        }
        val linePaint = Paint().apply {
            color = Color.rgb(220, 228, 225)
            strokeWidth = 1f
        }

        fun startPage() {
            page = document.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
            canvas = page?.canvas
            y = 48f
            val c = canvas ?: return
            c.drawText(if (pageNumber == 1) "UTANG - PAYMENT RECORD" else debt.name, left, y, mutedPaint)
            y += 24f
            c.drawText(debt.name, left, y, titlePaint)
            y += 24f
        }

        fun finishPage() {
            val c = canvas
            val currentPage = page
            if (c != null && currentPage != null) {
                c.drawText("Generated ${todayIso()}  |  Page $pageNumber", left, 824f, mutedPaint)
                document.finishPage(currentPage)
            }
            canvas = null
            page = null
            pageNumber++
        }

        fun ensureSpace(height: Float) {
            if (y + height > 804f) {
                finishPage()
                startPage()
            }
        }

        fun drawTable(rows: List<PaymentRow>) {
            val headings = listOf("DATE", "PAYMENT", "INTEREST", "PRINCIPAL", "BALANCE")
            val widths = listOf(90f, 105f, 105f, 105f, 130f)
            ensureSpace(40f)
            val c = canvas ?: return
            c.drawRect(left, y, right, y + 24f, Paint().apply {
                color = Color.rgb(232, 244, 241)
            })
            var x = left
            headings.forEachIndexed { index, heading ->
                c.drawText(heading, x + 6f, y + 16f, headingPaint.apply { textSize = 8f })
                x += widths[index]
            }
            y += 24f

            for (row in rows) {
                ensureSpace(22f)
                val current = canvas ?: return
                val values = listOf(
                    formatDate(row.date),
                    formatAmount(row.amountCents),
                    formatAmount(row.interestCents),
                    formatAmount(row.principalCents),
                    formatAmount(row.balanceCents)
                )
                var cellX = left
                values.forEachIndexed { index, value ->
                    current.drawText(value, cellX + 6f, y + 15f, textPaint)
                    cellX += widths[index]
                }
                current.drawLine(left, y + 21f, right, y + 21f, linePaint)
                y += 22f
            }
        }

        try {
            startPage()
            val c = canvas ?: return

            c.drawText("CURRENT BALANCE", left, y, headingPaint)
            y += 20f
            c.drawText(formatAmount(state.balanceCents), left, y + 5f, titlePaint.apply { textSize = 22f })
            y += 34f
            c.drawText(
                "${formatRate(debt.annualRateBps)} - ${debt.interestType.lowercase(Locale.ROOT)} interest",
                left,
                y,
                textPaint
            )
            y += 18f
            c.drawText(
                "${frequencyLabel(debt.frequency)} - ${formatAmount(debt.installmentCents)} per payment",
                left,
                y,
                textPaint
            )
            y += 18f
            debt.termMonths?.let {
                c.drawText("Calculated for a $it-month repayment term", left, y, textPaint)
                y += 18f
            }

            y += 12f
            c.drawText("PAYMENTS RECEIVED", left, y, headingPaint)
            y += 12f
            if (state.historyRows.isEmpty()) {
                c.drawText("No payments recorded.", left, y + 10f, textPaint)
                y += 28f
            } else {
                drawTable(state.historyRows)
            }

            y += 16f
            ensureSpace(36f)
            val projectedCanvas = canvas ?: return
            projectedCanvas.drawText("PROJECTED PAYMENTS", left, y, headingPaint)
            y += 12f
            when {
                projected == null -> {
                    projectedCanvas.drawText(
                        "The selected payment amount cannot pay off this debt.",
                        left,
                        y + 10f,
                        textPaint
                    )
                    y += 28f
                }
                projected.isEmpty() -> {
                    projectedCanvas.drawText("This debt is paid off.", left, y + 10f, textPaint)
                    y += 28f
                }
                else -> drawTable(projected)
            }

            finishPage()
            contentResolver.openOutputStream(uri)?.use { output ->
                document.writeTo(output)
                output.flush()
            } ?: throw java.io.IOException("Could not open the selected PDF location")
            Toast.makeText(this, "PDF downloaded", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Unable to create the PDF: ${e.message}", Toast.LENGTH_LONG).show()
        } finally {
            document.close()
        }
    }

    private fun buildProjectedRows(debt: Debt, state: DebtState, today: String): List<PaymentRow>? {
        if (state.balanceCents == 0L) return emptyList()
        val todayMillis = dateMillis(today) ?: return null
        var dueDate = nextDueDate(state.lastPaymentDate, debt.frequency) ?: return null
        var dueMillis = dateMillis(dueDate) ?: return null
        var skipped = 0
        while (dueMillis <= todayMillis && skipped < MAX_PROJECTION_PERIODS) {
            dueDate = nextDueDate(dueDate, debt.frequency) ?: return null
            dueMillis = dateMillis(dueDate) ?: return null
            skipped++
        }
        if (dueMillis <= todayMillis) return null

        var principal = state.principalCents
        var accruedInterest = state.interestCents
        var previousMillis = todayMillis
        val rows = mutableListOf<PaymentRow>()

        repeat(MAX_PROJECTION_PERIODS) {
            if (principal == 0L && accruedInterest == 0L) return rows
            val currentDueMillis = dateMillis(dueDate) ?: return null
            val days = (currentDueMillis - previousMillis) / MILLIS_PER_DAY
            val newInterest = calculateInterest(
                principal,
                accruedInterest,
                debt.annualRateBps,
                debt.interestType,
                debt.frequency,
                days
            )
                ?: return null
            accruedInterest = safeAdd(accruedInterest, newInterest) ?: return null
            val totalOwed = safeAdd(principal, accruedInterest) ?: return null
            if (totalOwed == 0L) return rows
            val paymentAmount = minOf(debt.installmentCents, totalOwed)
            val interestPaid = minOf(paymentAmount, accruedInterest)
            val principalPaid = paymentAmount - interestPaid
            accruedInterest -= interestPaid
            principal -= principalPaid
            rows.add(
                PaymentRow(
                    date = dueDate,
                    amountCents = paymentAmount,
                    interestCents = interestPaid,
                    principalCents = principalPaid,
                    balanceCents = safeAdd(principal, accruedInterest) ?: return null,
                    isProjected = true
                )
            )
            previousMillis = currentDueMillis
            dueDate = nextDueDate(dueDate, debt.frequency) ?: return null
        }
        return rows
    }

    private fun addPaymentTable(container: LinearLayout, rows: List<PaymentRow>) {
        val horizontal = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = true
        }
        val table = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBackground(CARD_BACKGROUND, 12, DIVIDER)
        }
        val headings = listOf("DATE", "PAYMENT", "INTEREST", "PRINCIPAL", "BALANCE")
        val widths = listOf(96, 100, 92, 100, 100)
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(SURFACE_SECONDARY)
        }
        headings.forEachIndexed { index, heading ->
            header.addView(
                tableCell(heading, widths[index], header = true),
                LinearLayout.LayoutParams(dp(widths[index]), dp(42))
            )
        }
        table.addView(header)

        rows.forEachIndexed { rowIndex, row ->
            val line = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setBackgroundColor(if (row.isProjected) TEAL_LIGHT else CARD_BACKGROUND)
            }
            val values = listOf(
                formatDate(row.date),
                formatAmount(row.amountCents),
                formatAmount(row.interestCents),
                formatAmount(row.principalCents),
                formatAmount(row.balanceCents)
            )
            values.forEachIndexed { index, value ->
                line.addView(
                    tableCell(value, widths[index], header = false),
                    LinearLayout.LayoutParams(dp(widths[index]), dp(44))
                )
            }
            table.addView(line)
            if (rowIndex < rows.lastIndex) {
                table.addView(View(this).apply {
                    setBackgroundColor(DIVIDER)
                }, LinearLayout.LayoutParams(-1, dp(1)))
            }
        }
        horizontal.addView(table)
        container.addView(horizontal, verticalParams(bottom = 4))
    }

    private fun tableCell(value: String, widthDp: Int, header: Boolean): TextView {
        return label(value, if (header) 10 else 11, if (header) MUTED_TEXT else PRIMARY_TEXT, bold = header).apply {
            gravity = Gravity.CENTER_VERTICAL or if (header) Gravity.START else Gravity.CENTER
            maxLines = 1
            setPadding(dp(8), 0, dp(8), 0)
            if (widthDp < 96) {
                textSize = 10f
            }
        }
    }

    private fun showRecordPayment(debtId: String) {
        val debt = debts.firstOrNull { it.id == debtId } ?: return
        val today = todayIso()
        val state = calculateDebtState(debt, today)
        if (state == null || state.balanceCents == 0L) {
            Toast.makeText(this, "There is no outstanding balance to pay.", Toast.LENGTH_SHORT).show()
            return
        }

        var selectedDate = today
        val amountField = textInput(
            "Amount received",
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        )
        val dateButton = Button(this).apply {
            isAllCaps = false
            setOnClickListener {
                showDatePicker(selectedDate) { newDate ->
                    selectedDate = newDate
                    text = getString(R.string.payment_date, formatDate(selectedDate))
                }
            }
        }
        dateButton.text = getString(R.string.payment_date, formatDate(selectedDate))
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(24), dp(4))
            addView(
                label("Outstanding balance: ${formatAmount(state.balanceCents)}", 14, MUTED_TEXT).apply {
                    setPadding(0, 0, 0, dp(12))
                }
            )
            addView(amountField, LinearLayout.LayoutParams(-1, dp(52)))
            addView(dateButton, LinearLayout.LayoutParams(-1, dp(48)).apply {
                topMargin = dp(8)
            })
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle("Record payment · ${debt.name}")
            .setView(form)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save payment", null)
            .create()
        dialog.setOnShowListener {
            styleAlertDialog(dialog)
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val amountCents = parseAmountCents(amountField.text.toString())
                if (amountCents == null || amountCents <= 0) {
                    amountField.error = "Enter an amount greater than 0"
                    return@setOnClickListener
                }
                if (selectedDate < debt.startDate) {
                    dateButton.error = null
                    Toast.makeText(this, "Payment date cannot be before this debt started.", Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                val latestDate = debt.payments.maxOfOrNull { it.paidDate }
                if (latestDate != null && selectedDate < latestDate) {
                    Toast.makeText(this, "Use a date on or after the latest recorded payment.", Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }

                val updatedDebt = debt.copy(
                    payments = debt.payments + DebtPayment(
                        id = UUID.randomUUID().toString(),
                        amountCents = amountCents,
                        paidDate = selectedDate
                    )
                )
                if (calculateDebtState(updatedDebt, today) == null) {
                    amountField.error = "Payment cannot exceed the amount owed on this date"
                    return@setOnClickListener
                }
                val index = debts.indexOfFirst { it.id == debt.id }
                if (index < 0) return@setOnClickListener
                debts[index] = updatedDebt
                saveDebts()
                dialog.dismiss()
                Toast.makeText(this, "Payment recorded", Toast.LENGTH_SHORT).show()
                showDebtDetails(debt.id)
            }
        }
        dialog.show()
    }

    private fun showDatePicker(initialDate: String, onDateSelected: (String) -> Unit) {
        val millis = dateMillis(initialDate) ?: System.currentTimeMillis()
        val calendar = Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.US).apply {
            timeInMillis = millis
        }
        val picker = DatePickerDialog(
            this,
            if (nightMode) {
                android.R.style.Theme_Material_Dialog_Alert
            } else {
                android.R.style.Theme_Material_Light_Dialog_Alert
            },
            { _: DatePicker, year: Int, month: Int, day: Int ->
                onDateSelected(String.format(Locale.US, "%04d-%02d-%02d", year, month + 1, day))
            },
            calendar.get(Calendar.YEAR),
            calendar.get(Calendar.MONTH),
            calendar.get(Calendar.DAY_OF_MONTH)
        )
        picker.datePicker.maxDate = System.currentTimeMillis()
        picker.show()
    }

    private fun styleAlertDialog(dialog: AlertDialog) {
        dialog.window?.setBackgroundDrawable(roundedBackground(CARD_BACKGROUND, 20))
        val decor = dialog.window?.decorView
        decor?.findViewById<TextView>(android.R.id.title)?.setTextColor(PRIMARY_TEXT)
        decor?.findViewById<TextView>(android.R.id.message)?.setTextColor(MUTED_TEXT)
        listOf(
            AlertDialog.BUTTON_POSITIVE,
            AlertDialog.BUTTON_NEGATIVE,
            AlertDialog.BUTTON_NEUTRAL
        ).forEach { which ->
            dialog.getButton(which)?.setTextColor(TEAL)
        }
    }

    private fun parseAmountCents(value: String): Long? {
        return try {
            BigDecimal(value.trim())
                .movePointRight(2)
                .setScale(0, RoundingMode.UNNECESSARY)
                .longValueExact()
                .takeIf { it <= MAX_AMOUNT_CENTS }
        } catch (_: NumberFormatException) {
            null
        } catch (_: ArithmeticException) {
            null
        }
    }

    private fun parseRateBps(value: String): Int? {
        return try {
            BigDecimal(value.trim())
                .movePointRight(2)
                .setScale(0, RoundingMode.UNNECESSARY)
                .intValueExact()
                .takeIf { it >= 0 }
        } catch (_: NumberFormatException) {
            null
        } catch (_: ArithmeticException) {
            null
        }
    }

    private fun formatAmount(cents: Long): String {
        return NumberFormat.getNumberInstance(Locale.getDefault()).apply {
            minimumFractionDigits = 2
            maximumFractionDigits = 2
        }.format(BigDecimal.valueOf(cents, 2))
    }

    private fun centsInputValue(cents: Long): String =
        BigDecimal.valueOf(cents, 2).toPlainString()

    private fun rateInputValue(basisPoints: Int): String =
        BigDecimal.valueOf(basisPoints.toLong(), 2).toPlainString()

    private fun formatRate(basisPoints: Int): String =
        "${BigDecimal.valueOf(basisPoints.toLong(), 2).toPlainString()}% APR"

    private fun formatDate(isoDate: String): String {
        val millis = dateMillis(isoDate) ?: return isoDate
        return SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(Date(millis))
    }

    private fun todayIso(): String {
        val calendar = Calendar.getInstance()
        return String.format(
            Locale.US,
            "%04d-%02d-%02d",
            calendar.get(Calendar.YEAR),
            calendar.get(Calendar.MONTH) + 1,
            calendar.get(Calendar.DAY_OF_MONTH)
        )
    }

    private fun dateMillis(isoDate: String): Long? {
        return try {
            SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                isLenient = false
                timeZone = TimeZone.getTimeZone("UTC")
            }.parse(isoDate)?.time
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: ParseException) {
            null
        }
    }

    private fun nextDueDate(fromDate: String, frequency: String): String? {
        val millis = dateMillis(fromDate) ?: return null
        val calendar = Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.US).apply {
            timeInMillis = millis
        }
        if (frequency == FREQUENCY_FORTNIGHT) {
            calendar.add(Calendar.DAY_OF_YEAR, 15)
        } else {
            calendar.add(Calendar.MONTH, 1)
        }
        return String.format(
            Locale.US,
            "%04d-%02d-%02d",
            calendar.get(Calendar.YEAR),
            calendar.get(Calendar.MONTH) + 1,
            calendar.get(Calendar.DAY_OF_MONTH)
        )
    }

    private fun dateAfterMonths(fromDate: String, months: Int): String? {
        val millis = dateMillis(fromDate) ?: return null
        val calendar = Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.US).apply {
            timeInMillis = millis
            add(Calendar.MONTH, months)
        }
        return String.format(
            Locale.US,
            "%04d-%02d-%02d",
            calendar.get(Calendar.YEAR),
            calendar.get(Calendar.MONTH) + 1,
            calendar.get(Calendar.DAY_OF_MONTH)
        )
    }

    private fun frequencyLabel(frequency: String): String =
        if (frequency == FREQUENCY_FORTNIGHT) "Every 15 days" else "Monthly"

    private fun safeAdd(left: Long, right: Long): Long? {
        if (right > 0 && left > Long.MAX_VALUE - right) return null
        if (right < 0 && left < Long.MIN_VALUE - right) return null
        return left + right
    }

    private fun loadDebts(): List<Debt> {
        val saved = preferences.getString(DEBTS_KEY, null) ?: return emptyList()
        return try {
            val array = JSONArray(saved)
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.getJSONObject(index)
                    val name = item.getString("name").trim()
                    val principal = item.optLong("principalCents", item.optLong("amountCents", 0))
                    val id = item.optString("id", UUID.randomUUID().toString())
                    val startDate = item.optString("startDate", todayIso())
                    val paymentsArray = item.optJSONArray("payments") ?: JSONArray()
                    val paymentEntries = buildList {
                        for (paymentIndex in 0 until paymentsArray.length()) {
                            val payment = paymentsArray.getJSONObject(paymentIndex)
                            add(
                                DebtPayment(
                                    id = payment.optString("id", UUID.randomUUID().toString()),
                                    amountCents = payment.getLong("amountCents"),
                                    paidDate = payment.getString("paidDate")
                                )
                            )
                        }
                    }
                    val legacy = !item.has("principalCents")
                    val frequency = item.optString("frequency", FREQUENCY_MONTHLY)
                        .takeIf { it == FREQUENCY_MONTHLY || it == FREQUENCY_FORTNIGHT }
                        ?: FREQUENCY_MONTHLY
                    val debt = Debt(
                        id = id,
                        name = name,
                        principalCents = principal,
                        annualRateBps = item.optInt("annualRateBps", 0),
                        interestType = if (item.optString("interestType") == INTEREST_COMPOUND) {
                            INTEREST_COMPOUND
                        } else {
                            INTEREST_SIMPLE
                        },
                        frequency = frequency,
                        installmentCents = item.optLong(
                            "installmentCents",
                            if (legacy) principal else 0
                        ),
                        termMonths = item.optInt("termMonths", 0)
                            .takeIf { it in 1..MAX_TERM_MONTHS },
                        startDate = startDate,
                        payments = paymentEntries
                    )
                    if (name.isEmpty() || principal <= 0 || debt.installmentCents <= 0 ||
                        debt.annualRateBps !in 0..MAX_ANNUAL_RATE_BPS ||
                        dateMillis(debt.startDate) == null
                    ) {
                        throw JSONException("Invalid saved debt at index $index")
                    }
                    add(debt)
                }
            }
        } catch (error: JSONException) {
            Toast.makeText(this, "Saved debt list could not be read.", Toast.LENGTH_LONG).show()
            emptyList()
        }
    }

    private fun saveDebts() {
        val array = JSONArray()
        debts.forEach { debt ->
            array.put(JSONObject().apply {
                put("id", debt.id)
                put("name", debt.name)
                put("principalCents", debt.principalCents)
                put("annualRateBps", debt.annualRateBps)
                put("interestType", debt.interestType)
                put("frequency", debt.frequency)
                put("installmentCents", debt.installmentCents)
                debt.termMonths?.let { put("termMonths", it) }
                put("startDate", debt.startDate)
                put("payments", JSONArray().apply {
                    debt.payments.forEach { payment ->
                        put(JSONObject().apply {
                            put("id", payment.id)
                            put("amountCents", payment.amountCents)
                            put("paidDate", payment.paidDate)
                        })
                    }
                })
            })
        }
        preferences.edit().putString(DEBTS_KEY, array.toString()).apply()
    }

    private fun textInput(hintText: String, inputTypeValue: Int): EditText {
        return EditText(this).apply {
            hint = hintText
            textSize = 14f
            setTextColor(PRIMARY_TEXT)
            setHintTextColor(MUTED_TEXT)
            inputType = inputTypeValue
            setSingleLine(true)
            setPadding(dp(12), 0, dp(12), 0)
            background = roundedBackground(SURFACE_SECONDARY, 12, OUTLINE)
        }
    }

    private fun choice(textValue: String): TextView {
        return TextView(this).apply {
            text = textValue
            isClickable = true
            isFocusable = true
            minimumHeight = dp(44)
        }
    }

    private fun label(
        textValue: String,
        sizeSp: Int,
        color: Int,
        bold: Boolean = false
    ): TextView {
        return TextView(this).apply {
            text = textValue
            textSize = sizeSp.toFloat()
            setTextColor(color)
            if (bold) {
                setTypeface(typeface, Typeface.BOLD)
            }
        }
    }

    private fun roundedBackground(color: Int, radiusDp: Int, strokeColor: Int? = null): GradientDrawable {
        return GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radiusDp).toFloat()
            if (strokeColor != null) {
                setStroke(dp(1), strokeColor)
            }
        }
    }

    private fun verticalParams(bottom: Int): LinearLayout.LayoutParams {
        return LinearLayout.LayoutParams(-1, -2).apply {
            bottomMargin = dp(bottom)
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        private const val PREFERENCES_NAME = "utang_debts"
        private const val DEBTS_KEY = "debts"
        private const val SCREEN_HOME = "home"
        private const val SCREEN_PEOPLE = "people"
        private const val SCREEN_ADD = "add"
        private const val SCREEN_DETAILS = "details"
        private const val CREATE_PDF_REQUEST = 4102
        private const val INTEREST_SIMPLE = "simple"
        private const val INTEREST_COMPOUND = "compound"
        private const val FREQUENCY_MONTHLY = "monthly"
        private const val FREQUENCY_FORTNIGHT = "fortnight"
        private const val MAX_ANNUAL_RATE_BPS = 100_000
        private const val MAX_AMOUNT_CENTS = 9_000_000_000_000_000L
        private const val MAX_PROJECTION_PERIODS = 600
        private const val MAX_TERM_MONTHS = 600
        private const val MAX_VISIBLE_PROJECTIONS = 12
        private const val MILLIS_PER_DAY = 86_400_000L
        private const val DAYS_PER_YEAR = 365.0
        private const val FORTNIGHT_DAYS = 15.0
        private const val NIGHT_MODE_KEY = "night_mode"

        init {
            System.loadLibrary("debt_core")
        }
    }
}
