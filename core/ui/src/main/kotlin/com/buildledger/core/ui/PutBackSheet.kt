package com.buildledger.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BlBottomSheet
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.BlTextField
import com.buildledger.core.designsystem.component.FieldStyle
import java.math.BigDecimal

/** Material goes from a work back into the store: left over, or recorded as used by mistake. [used] is how much counts as used there; [onSave] answers with what is wrong, or null. */
@Composable
fun PutBackSheet(material: String, unit: String, used: BigDecimal, onDismiss: () -> Unit, onSave: (BigDecimal, (String?) -> Unit) -> Unit) {
    var quantity by rememberSaveable { mutableStateOf("") }; var error by remember { mutableStateOf<String?>(null) }; val wrong = stringResource(R.string.back_wrong)
    BlBottomSheet(stringResource(R.string.back_title), onDismiss) { Column(Modifier.padding(horizontal = BlSpace.page), verticalArrangement = Arrangement.spacedBy(BlSpace.md)) {
        BlText(stringResource(R.string.back_used, material, used.qty(), unit), BlTheme.type.titleSm)
        BlText(stringResource(R.string.back_hint), BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceSecondary)
        BlTextField(quantity, { quantity = it; error = null }, label = stringResource(R.string.back_quantity), suffix = unit, style = FieldStyle.MONO, keyboardType = KeyboardType.Decimal, error = error)
        BlButton(stringResource(R.string.back_save), Modifier.fillMaxWidth(), icon = "undo") {
            val n = quantity.replace(",", "").toBigDecimalOrNull(); if (n == null || n.signum() <= 0) error = wrong else onSave(n) { e -> if (e == null) onDismiss() else error = e }
        }
    } }
}
