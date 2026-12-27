package com.buildledger.feature.vault

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.buildledger.core.designsystem.component.BlTabPage
import com.buildledger.core.navigation.S206PhotosDocumentsVault
import com.buildledger.core.navigation.S207SitePhotosGallery
import com.buildledger.core.navigation.S208PhotoDetailViewer
import com.buildledger.core.navigation.S209TagSaveSitePhoto
import com.buildledger.core.navigation.S210BeforeAfterComparison
import com.buildledger.core.navigation.S211BillsReceiptsVault
import com.buildledger.core.navigation.S212BillDocumentDetail
import com.buildledger.core.navigation.S213AttachBillOrPdf
import com.buildledger.core.navigation.S214ArchitecturalDrawings
import com.buildledger.core.navigation.S215OfflineDrawingViewer
import com.buildledger.core.navigation.S216SignedAgreementsVault
import com.buildledger.core.navigation.S217FilterPhotosDocs
import com.buildledger.core.navigation.S218ExportDocumentSheet
import com.buildledger.core.navigation.S219DeleteDocumentDialog
import com.buildledger.core.navigation.S220DocumentsEmptyState

/** Photos and documents vault (206–220). Everything stays in the app's private storage. */
fun NavGraphBuilder.vaultGraph(nav: NavController) {
    composable<S206PhotosDocumentsVault> { BlTabPage { VaultHubScreen(nav) } }
    composable<S207SitePhotosGallery> { SitePhotosGallery(nav) }
    composable<S208PhotoDetailViewer> { PhotoDetailViewer(nav) }
    composable<S209TagSaveSitePhoto> { TagSaveSitePhoto(nav) }
    composable<S210BeforeAfterComparison> { BeforeAfterScreen(nav) }
    composable<S211BillsReceiptsVault> { BillsVaultScreen(nav) }
    composable<S212BillDocumentDetail> { DocumentDetailScreen(nav, it.toRoute<S212BillDocumentDetail>().attachmentId) }
    composable<S213AttachBillOrPdf> { AttachDocumentScreen(nav) }
    composable<S214ArchitecturalDrawings> { DrawingsScreen(nav) }
    composable<S215OfflineDrawingViewer> { DocumentViewerScreen(nav, it.toRoute<S215OfflineDrawingViewer>().attachmentId) }
    composable<S216SignedAgreementsVault> { AgreementsScreen(nav) }
    composable<S217FilterPhotosDocs> { VaultFilterScreen(nav) }
    composable<S218ExportDocumentSheet> { ExportDocumentScreen(nav) }
    composable<S219DeleteDocumentDialog> { DeleteDocumentScreen(nav, it.toRoute<S219DeleteDocumentDialog>().attachmentId) }
    composable<S220DocumentsEmptyState> { VaultEmptyScreen(nav) }
}
