package com.buildledger.feature.importer

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.buildledger.core.navigation.S221SmartImportOfflineOcr
import com.buildledger.core.navigation.S222OfflineBillOcrScanner
import com.buildledger.core.navigation.S223ReviewOcrFields
import com.buildledger.core.navigation.S224ParseContractorText
import com.buildledger.core.navigation.S225ImportCsvFile
import com.buildledger.core.navigation.S226MapCsvColumns
import com.buildledger.core.navigation.S227ImportPreview
import com.buildledger.core.navigation.S228ImportSuccess
import com.buildledger.core.navigation.S229LowConfidenceOcr
import com.buildledger.core.navigation.S230ImportErrorState

/** Smart import and offline OCR (221–230). Everything runs on the device. */
fun NavGraphBuilder.importerGraph(nav: NavController) {
    composable<S221SmartImportOfflineOcr> { ImportHubScreen(nav) }
    composable<S222OfflineBillOcrScanner> { BillScannerScreen(nav) }
    composable<S223ReviewOcrFields> { ReviewOcrScreen(nav, it.toRoute<S223ReviewOcrFields>().attachmentId) }
    composable<S224ParseContractorText> { ParseTextScreen(nav) }
    composable<S225ImportCsvFile> { ImportCsvScreen(nav) }
    composable<S226MapCsvColumns> { MapColumnsScreen(nav) }
    composable<S227ImportPreview> { ImportPreviewScreen(nav) }
    composable<S228ImportSuccess> { ImportSuccessScreen(nav, it.toRoute<S228ImportSuccess>().importId) }
    composable<S229LowConfidenceOcr> { LowConfidenceScreen(nav) }
    composable<S230ImportErrorState> { ImportErrorScreen(nav) }
}
