package com.buildledger.feature.materials

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.buildledger.core.navigation.S176MaterialsInventoryHub
import com.buildledger.core.navigation.S177AllMaterialsCatalog
import com.buildledger.core.navigation.S178MaterialDetail
import com.buildledger.core.navigation.S179RecordMaterialPurchase
import com.buildledger.core.navigation.S180RecordSiteConsumption
import com.buildledger.core.navigation.S181LowStockAlerts
import com.buildledger.core.navigation.S182StockMovementLog
import com.buildledger.core.navigation.S183SuppliersDirectory
import com.buildledger.core.navigation.S184SupplierDetail
import com.buildledger.core.navigation.S185AddSupplier
import com.buildledger.core.navigation.S186EditSupplier
import com.buildledger.core.navigation.S187PurchaseOrders
import com.buildledger.core.navigation.S188CreatePurchaseOrder
import com.buildledger.core.navigation.S189VerifyDeliveryChallan
import com.buildledger.core.navigation.S190SupplierPayment
import com.buildledger.core.navigation.S191SupplierRateComparison
import com.buildledger.core.navigation.S192MaterialWastageAudit
import com.buildledger.core.navigation.S193FilterMaterials
import com.buildledger.core.navigation.S194DeleteMaterialDialog
import com.buildledger.core.navigation.S195MaterialsEmptyState
import com.buildledger.core.navigation.S299Purchase

/** Materials, inventory and suppliers (176–195). Implemented screens are listed in docs/SCREEN_IMPLEMENTATION_MATRIX.csv. */
fun NavGraphBuilder.materialsGraph(nav: NavController) {
    composable<S176MaterialsInventoryHub> { MaterialsHubScreen(nav) }
    composable<S177AllMaterialsCatalog> { MaterialsCatalogScreen(nav) }
    composable<S178MaterialDetail> { MaterialDetailScreen(nav, it.toRoute<S178MaterialDetail>().materialId) }
    composable<S179RecordMaterialPurchase> { it.toRoute<S179RecordMaterialPurchase>().let { r -> RecordPurchaseScreen(nav, r.materialId, r.accountId, r.purchaseId) } }
    composable<S180RecordSiteConsumption> { it.toRoute<S180RecordSiteConsumption>().let { r -> RecordConsumptionScreen(nav, r.materialId, r.accountId) } }
    composable<S181LowStockAlerts> { LowStockScreen(nav) }
    composable<S182StockMovementLog> { StockMovementLogScreen(nav) }
    composable<S183SuppliersDirectory> { SuppliersScreen(nav) }
    composable<S184SupplierDetail> { SupplierDetailScreen(nav, it.toRoute<S184SupplierDetail>().supplierId) }
    composable<S185AddSupplier> { SupplierFormScreen(nav, null) }
    composable<S186EditSupplier> { SupplierFormScreen(nav, it.toRoute<S186EditSupplier>().supplierId) }
    composable<S187PurchaseOrders> { PurchaseOrdersScreen(nav) }
    composable<S188CreatePurchaseOrder> { CreatePurchaseOrderScreen(nav) }
    composable<S189VerifyDeliveryChallan> { VerifyChallanScreen(nav, it.toRoute<S189VerifyDeliveryChallan>().purchaseId) }
    composable<S299Purchase> { PurchaseScreen(nav, it.toRoute<S299Purchase>().purchaseId) }
    composable<S190SupplierPayment> { SupplierPaymentScreen(nav, it.toRoute<S190SupplierPayment>().supplierId) }
    composable<S191SupplierRateComparison> { RateComparisonScreen(nav) }
    composable<S192MaterialWastageAudit> { MaterialAuditScreen(nav) }
    composable<S193FilterMaterials> { MaterialFilterScreen(nav) }
    composable<S194DeleteMaterialDialog> { ArchiveMaterialScreen(nav, it.toRoute<S194DeleteMaterialDialog>().materialId) }
    composable<S195MaterialsEmptyState> { MaterialsEmptyScreen(nav) }
}
