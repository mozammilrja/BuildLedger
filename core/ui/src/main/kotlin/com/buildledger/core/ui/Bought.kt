package com.buildledger.core.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlDivider
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.blClickable
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import java.math.BigDecimal

/** One material in a list of what was bought: how much of it, for how much each, and for which works. */
data class BoughtLine(val id: Long, val name: String, val quantity: BigDecimal, val unit: String, val rate: Money, val amount: Money, val works: List<String>)

/** "45 box at ₹1,574 · Tiles & flooring". */
@Composable
fun BoughtLine.detail(): String {
    val much = stringResource(R.string.bought_line, IndianFormat.quantity(quantity), unit, rate.inr())
    return if (works.isEmpty()) stringResource(R.string.bought_for, much, stringResource(R.string.bought_store)) else stringResource(R.string.bought_for, much, works.joinToString())
}

/** The materials with what they cost, as on the page of a work (298): on Home (006) and in the store (176). A tap opens the material. */
@Composable
fun BoughtCard(lines: List<BoughtLine>, modifier: Modifier = Modifier, onOpen: (Long) -> Unit) =
    BlCard(modifier.fillMaxWidth(), padding = PaddingValues(horizontal = BlSpace.md, vertical = BlSpace.xs), verticalSpacing = 0.dp) {
        lines.forEachIndexed { i, l ->
            if (i > 0) BlDivider()
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).blClickable { onOpen(l.id) }.padding(vertical = BlSpace.sm), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = BlSpace.sm)) { BlText(l.name, BlTheme.type.titleSm, maxLines = 2); BlText(l.detail(), BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceSecondary, maxLines = 2) }
                BlText(l.amount.inr(), BlTheme.type.monoSm)
            }
        }
    }
