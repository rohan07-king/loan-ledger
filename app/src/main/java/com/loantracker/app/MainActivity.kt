package com.loantracker.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.pow

data class LoanItem(
    val id: Int,
    val lender: String,
    val outstanding: Double,
    val monthlyEmi: Double,
    val isActive: Boolean = true
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.background
            ) {
                LoanLedgerScreen()
            }
        }
    }
}

private fun formatInr(amount: Double): String {
    val formatter = NumberFormat.getCurrencyInstance(Locale("en", "IN"))
    formatter.maximumFractionDigits = 0
    return formatter.format(amount)
}

private fun calculateEmi(principal: Double, annualRate: Double, months: Int): Double {
    if (principal <= 0.0 || months <= 0) return 0.0
    val r = (annualRate / 12.0) / 100.0
    if (r == 0.0) return principal / months
    val factor = (1.0 + r).pow(months)
    return (principal * r * factor) / (factor - 1.0)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoanLedgerScreen() {
    val loans = remember {
        mutableStateListOf(
            LoanItem(1, "DMI Finance", 9352.0, 1169.0, true),
            LoanItem(2, "mPokket", 8772.0, 0.0, true),
            LoanItem(3, "KreditBee", 0.0, 0.0, false)
        )
    }

    var showAddDialog by remember { mutableStateOf(false) }

    val totalOutstanding = loans.sumOf { it.outstanding }
    val totalMonthlyEmi = loans.filter { it.isActive }.sumOf { it.monthlyEmi }
    val activeCount = loans.count { it.isActive }
    val closedCount = loans.count { !it.isActive }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Personal Loan & EMI Ledger", style = MaterialTheme.typography.titleMedium)
                        Text("Version 5.0 • Local Preview", style = MaterialTheme.typography.labelSmall)
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { showAddDialog = true }) {
                Text("+ Add")
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    SummaryCard(
                        title = "TOTAL OUTSTANDING",
                        value = formatInr(totalOutstanding),
                        modifier = Modifier.weight(1f)
                    )
                    SummaryCard(
                        title = "MONTHLY EMI",
                        value = formatInr(totalMonthlyEmi),
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    SummaryCard(
                        title = "ACTIVE LOANS",
                        value = activeCount.toString(),
                        modifier = Modifier.weight(1f)
                    )
                    SummaryCard(
                        title = "CLOSED LOANS",
                        value = closedCount.toString(),
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            item {
                Text(
                    text = "Loan Accounts (${loans.size})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }

            items(loans, key = { it.id }) { item ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text(item.lender, fontWeight = FontWeight.SemiBold)
                            Text(
                                text = if (item.isActive) "EMI: ${formatInr(item.monthlyEmi)}/mo" else "Closed",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        Text(
                            text = formatInr(item.outstanding),
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        AddLoanDialog(
            onDismiss = { showAddDialog = false },
            onSave = { lender, principal, rate, months ->
                val emi = calculateEmi(principal, rate, months)
                val nextId = (loans.maxOfOrNull { it.id } ?: 0) + 1
                loans.add(
                    0,
                    LoanItem(
                        id = nextId,
                        lender = lender.ifBlank { "New Loan" },
                        outstanding = principal,
                        monthlyEmi = emi,
                        isActive = principal > 0.0
                    )
                )
                showAddDialog = false
            }
        )
    }
}

@Composable
private fun SummaryCard(title: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier = modifier) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(title, style = MaterialTheme.typography.labelSmall)
            Spacer(modifier = Modifier.height(4.dp))
            Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun AddLoanDialog(
    onDismiss: () -> Unit,
    onSave: (lender: String, principal: Double, rate: Double, months: Int) -> Unit
) {
    var lender by remember { mutableStateOf("") }
    var principalText by remember { mutableStateOf("") }
    var rateText by remember { mutableStateOf("12") }
    var monthsText by remember { mutableStateOf("12") }

    val principal = principalText.toDoubleOrNull() ?: 0.0
    val rate = rateText.toDoubleOrNull() ?: 0.0
    val months = monthsText.toIntOrNull() ?: 0
    val previewEmi = calculateEmi(principal, rate, months)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Loan & Calculate EMI") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = lender,
                    onValueChange = { lender = it },
                    label = { Text("Lender name") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = principalText,
                    onValueChange = { principalText = it },
                    label = { Text("Principal (₹)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true
                )
                OutlinedTextField(
                    value = rateText,
                    onValueChange = { rateText = it },
                    label = { Text("Annual Interest (%)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true
                )
                OutlinedTextField(
                    value = monthsText,
                    onValueChange = { monthsText = it },
                    label = { Text("Tenure (months)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true
                )
                Text("Estimated EMI: ${formatInr(previewEmi)}/mo", fontWeight = FontWeight.SemiBold)
            }
        },
        confirmButton = {
            Button(onClick = { onSave(lender, principal, rate, months) }) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
