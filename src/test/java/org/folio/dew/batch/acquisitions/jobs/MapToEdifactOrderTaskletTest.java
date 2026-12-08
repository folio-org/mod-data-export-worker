package org.folio.dew.batch.acquisitions.jobs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.folio.dew.domain.dto.JobParameterNames.ACQ_EXPORT_PIECES;
import static org.folio.dew.utils.TestUtils.getMockData;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.verify;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import org.assertj.core.api.Assertions;
import org.folio.dew.domain.dto.ExportConfigCollection;
import org.folio.dew.domain.dto.PoLine;
import org.folio.dew.domain.dto.PoLineCollection;
import org.folio.dew.domain.dto.PurchaseOrder;
import org.folio.dew.domain.dto.PurchaseOrderCollection;
import org.folio.dew.domain.dto.acquisitions.edifact.Organization;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.ExitStatus;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.infrastructure.item.ExecutionContext;
import org.springframework.batch.test.JobOperatorTestUtils;
import org.springframework.beans.factory.annotation.Autowired;

import com.fasterxml.jackson.databind.node.ObjectNode;

import lombok.SneakyThrows;

class MapToEdifactOrderTaskletTest extends MapToEdifactTaskletAbstractTest {

  private static final String DATA_EXPORT_CONFIGS_PATH = "edifact/dataExportConfigs.json";
  private static final String SAMPLE_CSV_ORDERS_EXPORT = "edifact/edifactOrdersExportCsv.json";
  private static final String SAMPLE_EDI_ORDERS_EXPORT_MISSING_FIELDS = "edifact/edifactOrdersExportWithoutRequiredFields.json";
  private static final String PO_LINE_ID_1 = "50fb922c-3fa9-494e-a972-f541df9b877e";
  private static final String PO_LINE_ID_2 = "0009662b-8b80-4001-b704-ca10971f222d";

  @Autowired
  Job edifactOrdersExportJob;

  private List<PurchaseOrder> orders;
  private List<PoLine> poLines;

  @BeforeEach
  @SneakyThrows
  @Override
  protected void setUp() {
    super.setUp();
    edifactExportJob = edifactOrdersExportJob;
    orders = objectMapper.readValue(getMockData(SAMPLE_PURCHASE_ORDERS_PATH), PurchaseOrderCollection.class).getPurchaseOrders();
    poLines = objectMapper.readValue(getMockData(SAMPLE_PO_LINES_PATH), PoLineCollection.class).getPoLines();

    Organization organization = new Organization();
    organization.setCode("GOBI");
    doReturn(organization).when(organizationsService).getOrganizationById(anyString());
  }

  @Test
  void testEdifactOrdersExport() throws Exception {
    JobOperatorTestUtils testLauncher = createTestLauncher(edifactExportJob);
    String cqlString = "(purchaseOrder.workflowStatus==Open)" +
      " AND (purchaseOrder.vendor==d0fb5aa0-cdf1-11e8-a8d5-f2801f1b9fd1)" +
      " AND (cql.allRecords=1 NOT purchaseOrder.manualPo==true)" +
      " AND (automaticExport==true)" +
      " AND (cql.allRecords=1 NOT lastEDIExportDate=\"\")" +
      " AND (acquisitionMethod==(\"306489dd-0053-49ee-a068-c316444a8f55\"))" +
      " AND (vendorDetail.vendorAccount==(\"BRXXXXX-01\"))";
    doReturn(poLines).when(ordersService).getPoLinesByQuery(cqlString);
    doReturn(orders).when(ordersService).getPurchaseOrdersByIds(anyList());
    doReturn("test1").when(edifactMapper).convertForExport(any(), any(), any(), anyString());

    JobExecution jobExecution = testLauncher.startStep(MAP_TO_EDIFACT_STEP, getJobParameters(getEdifactExportConfig(SAMPLE_EDI_ORDERS_EXPORT)), new ExecutionContext());

    Assertions.assertThat(jobExecution.getExitStatus()).isEqualTo(ExitStatus.COMPLETED);
    verify(ordersService).getPoLinesByQuery(cqlString);
    verify(ordersService).getPurchaseOrdersByIds(anyList());
    assertThat(jobExecution.getExecutionContext().getString(ACQ_EXPORT_PIECES)).isEqualTo("[]");
  }

  @Test
  void testEdifactOrdersExportDefaultConfig() throws Exception {
    JobOperatorTestUtils testLauncher = createTestLauncher(edifactExportJob);
    String cqlString = "(purchaseOrder.workflowStatus==Open)" +
      " AND (purchaseOrder.vendor==d0fb5aa0-cdf1-11e8-a8d5-f2801f1b9fd1)" +
      " AND (cql.allRecords=1 NOT purchaseOrder.manualPo==true)" +
      " AND (automaticExport==true)" +
      " AND (cql.allRecords=1 NOT lastEDIExportDate=\"\")" +
      " AND (acquisitionMethod==(\"306489dd-0053-49ee-a068-c316444a8f55\"))";
    String configSql = "configName==EDIFACT_ORDERS_EXPORT_d0fb5aa0-cdf1-11e8-a8d5-f2801f1b9fd1*";
    ExportConfigCollection exportConfigCollection = new ExportConfigCollection();
    exportConfigCollection.setTotalRecords(1);
    poLines.getFirst().getVendorDetail().setVendorAccount(null);
    doReturn(poLines).when(ordersService).getPoLinesByQuery(cqlString);
    doReturn(exportConfigCollection).when(dataExportSpringClient).getExportConfigs(configSql);
    doReturn(orders).when(ordersService).getPurchaseOrdersByIds(anyList());
    doReturn("test1").when(edifactMapper).convertForExport(any(), any(), any(), anyString());

    var exportConfig = getEdifactExportConfig(SAMPLE_EDI_ORDERS_EXPORT, true);
    JobExecution jobExecution = testLauncher.startStep(MAP_TO_EDIFACT_STEP, getJobParameters(exportConfig), new ExecutionContext());

    Assertions.assertThat(jobExecution.getExitStatus()).isEqualTo(ExitStatus.COMPLETED);
    verify(ordersService).getPoLinesByQuery(cqlString);
    verify(ordersService).getPurchaseOrdersByIds(anyList());
  }

  @Test
  void testEdifactOrdersExportDefaultConfigWithTwoExportConfigs() throws Exception {
    JobOperatorTestUtils testLauncher = createTestLauncher(edifactExportJob);
    String cqlString = "(purchaseOrder.workflowStatus==Open)" +
      " AND (purchaseOrder.vendor==d0fb5aa0-cdf1-11e8-a8d5-f2801f1b9fd1)" +
      " AND (cql.allRecords=1 NOT purchaseOrder.manualPo==true)" +
      " AND (automaticExport==true)" +
      " AND (cql.allRecords=1 NOT lastEDIExportDate=\"\")" +
      " AND (acquisitionMethod==(\"306489dd-0053-49ee-a068-c316444a8f55\"))" +
      " AND (cql.allRecords=1 NOT vendorDetail.vendorAccount==(\"org1\" or \"org2\"))";
    String configSql = "configName==EDIFACT_ORDERS_EXPORT_d0fb5aa0-cdf1-11e8-a8d5-f2801f1b9fd1*";
    ExportConfigCollection exportConfigCollection = objectMapper.readValue(getMockData(DATA_EXPORT_CONFIGS_PATH), ExportConfigCollection.class);
    poLines.getFirst().getVendorDetail().setVendorAccount(null);
    doReturn(poLines).when(ordersService).getPoLinesByQuery(cqlString);
    doReturn(exportConfigCollection).when(dataExportSpringClient).getExportConfigs(configSql);
    doReturn(orders).when(ordersService).getPurchaseOrdersByIds(anyList());
    doReturn("test1").when(edifactMapper).convertForExport(any(), any(), any(), anyString());

    var exportConfig = getEdifactExportConfig(SAMPLE_EDI_ORDERS_EXPORT, true);
    JobExecution jobExecution = testLauncher.startStep(MAP_TO_EDIFACT_STEP, getJobParameters(exportConfig), new ExecutionContext());

    Assertions.assertThat(jobExecution.getExitStatus()).isEqualTo(ExitStatus.COMPLETED);
    verify(ordersService).getPoLinesByQuery(cqlString);
    verify(ordersService).getPurchaseOrdersByIds(anyList());
  }

  @Test
  void testEdifactOrdersExportDefaultConfigWithTwoExportConfigsWithoutAccounts() throws Exception {
    JobOperatorTestUtils testLauncher = createTestLauncher(edifactExportJob);
    String cqlString = "(purchaseOrder.workflowStatus==Open)" +
      " AND (purchaseOrder.vendor==d0fb5aa0-cdf1-11e8-a8d5-f2801f1b9fd1)" +
      " AND (cql.allRecords=1 NOT purchaseOrder.manualPo==true)" +
      " AND (automaticExport==true)" +
      " AND (cql.allRecords=1 NOT lastEDIExportDate=\"\")" +
      " AND (acquisitionMethod==(\"306489dd-0053-49ee-a068-c316444a8f55\"))";
    String configSql = "configName==EDIFACT_ORDERS_EXPORT_d0fb5aa0-cdf1-11e8-a8d5-f2801f1b9fd1*";
    ExportConfigCollection exportConfigCollection = objectMapper.readValue(getMockData(DATA_EXPORT_CONFIGS_PATH), ExportConfigCollection.class);
    exportConfigCollection.getConfigs().forEach(config ->
      config.getExportTypeSpecificParameters().getVendorEdiOrdersExportConfig().getEdiConfig().setAccountNoList(List.of()));
    poLines.getFirst().getVendorDetail().setVendorAccount(null);
    doReturn(poLines).when(ordersService).getPoLinesByQuery(cqlString);
    doReturn(exportConfigCollection).when(dataExportSpringClient).getExportConfigs(configSql);
    doReturn(orders).when(ordersService).getPurchaseOrdersByIds(anyList());
    doReturn("test1").when(edifactMapper).convertForExport(any(), any(), any(), anyString());

    var exportConfig = getEdifactExportConfig(SAMPLE_EDI_ORDERS_EXPORT, true);
    JobExecution jobExecution = testLauncher.startStep(MAP_TO_EDIFACT_STEP, getJobParameters(exportConfig), new ExecutionContext());

    Assertions.assertThat(jobExecution.getExitStatus()).isEqualTo(ExitStatus.COMPLETED);
    verify(ordersService).getPoLinesByQuery(cqlString);
    verify(ordersService).getPurchaseOrdersByIds(anyList());
  }

  @Test
  void testEdifactOrdersExportDefaultConfigIgnoresAccountsOfDefaultConfigs() throws Exception {
    JobOperatorTestUtils testLauncher = createTestLauncher(edifactExportJob);
    String cqlString = "(purchaseOrder.workflowStatus==Open)" +
      " AND (purchaseOrder.vendor==d0fb5aa0-cdf1-11e8-a8d5-f2801f1b9fd1)" +
      " AND (cql.allRecords=1 NOT purchaseOrder.manualPo==true)" +
      " AND (automaticExport==true)" +
      " AND (cql.allRecords=1 NOT lastEDIExportDate=\"\")" +
      " AND (acquisitionMethod==(\"306489dd-0053-49ee-a068-c316444a8f55\"))" +
      " AND (cql.allRecords=1 NOT vendorDetail.vendorAccount==(\"org1\" or \"org2\"))";
    String configSql = "configName==EDIFACT_ORDERS_EXPORT_d0fb5aa0-cdf1-11e8-a8d5-f2801f1b9fd1*";
    ExportConfigCollection exportConfigCollection = objectMapper.readValue(getMockData(DATA_EXPORT_CONFIGS_PATH), ExportConfigCollection.class);
    // account numbers left over from before the integration was switched to default
    exportConfigCollection.getConfigs().stream()
      .map(config -> config.getExportTypeSpecificParameters().getVendorEdiOrdersExportConfig())
      .filter(config -> Boolean.TRUE.equals(config.getIsDefaultConfig()))
      .forEach(config -> config.getEdiConfig().setAccountNoList(List.of("BRXXXXX-01")));
    poLines.getFirst().getVendorDetail().setVendorAccount(null);
    doReturn(poLines).when(ordersService).getPoLinesByQuery(cqlString);
    doReturn(exportConfigCollection).when(dataExportSpringClient).getExportConfigs(configSql);
    doReturn(orders).when(ordersService).getPurchaseOrdersByIds(anyList());
    doReturn("test1").when(edifactMapper).convertForExport(any(), any(), any(), anyString());

    var exportConfig = getEdifactExportConfig(SAMPLE_EDI_ORDERS_EXPORT, true);
    JobExecution jobExecution = testLauncher.startStep(MAP_TO_EDIFACT_STEP, getJobParameters(exportConfig), new ExecutionContext());

    Assertions.assertThat(jobExecution.getExitStatus()).isEqualTo(ExitStatus.COMPLETED);
    verify(ordersService).getPoLinesByQuery(cqlString);
    verify(ordersService).getPurchaseOrdersByIds(anyList());
  }

  @Test
  void testEdifactOrdersExportMissingRequiredFields() throws Exception {
    JobOperatorTestUtils testLauncher = createTestLauncher(edifactExportJob);
    JobExecution jobExecution = testLauncher.startStep(MAP_TO_EDIFACT_STEP, getJobParameters(getEdifactExportConfig(SAMPLE_EDI_ORDERS_EXPORT_MISSING_FIELDS)), new ExecutionContext());
    var status = new ArrayList<>(jobExecution.getStepExecutions()).getFirst().getStatus();

    assertEquals(BatchStatus.FAILED, status);
    assertThat(jobExecution.getExitStatus().getExitCode()).isEqualTo(ExitStatus.FAILED.getExitCode());
    assertThat(jobExecution.getExitStatus().getExitDescription()).contains("Export configuration is incomplete, missing required fields: [libEdiCode, vendorEdiType]");
  }

  @Test
  void testCsvOrdersExport() throws Exception {
    JobOperatorTestUtils testLauncher = createTestLauncher(edifactExportJob);
    String cqlString = "(purchaseOrder.workflowStatus==Open)" +
      " AND (purchaseOrder.vendor==d0fb5aa0-cdf1-11e8-a8d5-f2801f1b9fd1)" +
      " AND (cql.allRecords=1 NOT purchaseOrder.manualPo==true)" +
      " AND (automaticExport==true)" +
      " AND (cql.allRecords=1 NOT lastEDIExportDate=\"\")" +
      " AND (acquisitionMethod==(\"306489dd-0053-49ee-a068-c316444a8f55\"))" +
      " AND (vendorDetail.vendorAccount==(\"BRXXXXX-01\"))";
    doReturn(poLines).when(ordersService).getPoLinesByQuery(cqlString);
    doReturn(orders).when(ordersService).getPurchaseOrdersByIds(anyList());
    doReturn("csv-content").when(orderCsvMapper).convertForExport(any(), any(), any(), anyString());

    JobExecution jobExecution = testLauncher.startStep(MAP_TO_EDIFACT_STEP, getJobParameters(getEdifactExportConfig(SAMPLE_CSV_ORDERS_EXPORT)), new ExecutionContext());

    Assertions.assertThat(jobExecution.getExitStatus()).isEqualTo(ExitStatus.COMPLETED);
    verify(ordersService).getPoLinesByQuery(cqlString);
    verify(ordersService).getPurchaseOrdersByIds(anyList());
    verify(orderCsvMapper).convertForExport(any(), any(), any(), anyString());
  }

  @Test
  void testCsvOrdersExportDoesNotRequireEdiFields() throws Exception {
    JobOperatorTestUtils testLauncher = createTestLauncher(edifactExportJob);
    // Use CSV config without EDI-specific fields - should not fail validation
    var csvConfig = getEdifactExportConfig(SAMPLE_CSV_ORDERS_EXPORT);
    // Remove EDI-specific fields that would cause validation failure for EDI format
    var ediConfig = (ObjectNode) csvConfig.get("ediConfig");
    ediConfig.remove("libEdiType");
    ediConfig.remove("libEdiCode");
    ediConfig.remove("vendorEdiType");
    ediConfig.remove("vendorEdiCode");

    doReturn(poLines).when(ordersService).getPoLinesByQuery(anyString());
    doReturn(orders).when(ordersService).getPurchaseOrdersByIds(anyList());
    doReturn("csv-content").when(orderCsvMapper).convertForExport(any(), any(), any(), anyString());

    JobExecution jobExecution = testLauncher.startStep(MAP_TO_EDIFACT_STEP, getJobParameters(csvConfig), new ExecutionContext());

    Assertions.assertThat(jobExecution.getExitStatus()).isEqualTo(ExitStatus.COMPLETED);
  }

  @Test
  void testEdifactOrdersExportManualByPoLineIds() throws Exception {
    JobOperatorTestUtils testLauncher = createTestLauncher(edifactExportJob);
    // Manual execution by a user: id restriction added, automaticExport and manualPo dropped, all other config filters kept
    String cqlString = "(purchaseOrder.workflowStatus==Open)" +
      " AND (purchaseOrder.vendor==d0fb5aa0-cdf1-11e8-a8d5-f2801f1b9fd1)" +
      " AND (id==(\"" + PO_LINE_ID_1 + "\" or \"" + PO_LINE_ID_2 + "\"))" +
      " AND (cql.allRecords=1 NOT lastEDIExportDate=\"\")" +
      " AND (acquisitionMethod==(\"306489dd-0053-49ee-a068-c316444a8f55\"))" +
      " AND (vendorDetail.vendorAccount==(\"BRXXXXX-01\"))";
    doReturn(poLines).when(ordersService).getPoLinesByQuery(cqlString);
    doReturn(orders).when(ordersService).getPurchaseOrdersByIds(anyList());
    doReturn("test1").when(edifactMapper).convertForExport(any(), any(), any(), anyString());

    var exportConfig = getEdifactExportConfig(SAMPLE_EDI_ORDERS_EXPORT, List.of(PO_LINE_ID_1, PO_LINE_ID_2));
    JobExecution jobExecution = testLauncher.startStep(MAP_TO_EDIFACT_STEP, getManualExecutionJobParameters(exportConfig), new ExecutionContext());

    Assertions.assertThat(jobExecution.getExitStatus()).isEqualTo(ExitStatus.COMPLETED);
    verify(ordersService).getPoLinesByQuery(cqlString);
    verify(ordersService).getPurchaseOrdersByIds(anyList());
  }

  @Test
  void testEdifactOrdersExportManualByPoLineIdsEnclosesCraftedIds() throws Exception {
    JobOperatorTestUtils testLauncher = createTestLauncher(edifactExportJob);
    // A crafted po line id must not break out of the id==(...) term: it is enclosed in quotes, so the parentheses
    // it contains stay inside a quoted value and the Open/vendor filters keep their AND relationship.
    var craftedId = "x)) or ((cql.allRecords=1";
    String cqlString = "(purchaseOrder.workflowStatus==Open)" +
      " AND (purchaseOrder.vendor==d0fb5aa0-cdf1-11e8-a8d5-f2801f1b9fd1)" +
      " AND (id==(\"" + PO_LINE_ID_1 + "\" or \"" + craftedId + "\"))" +
      " AND (cql.allRecords=1 NOT lastEDIExportDate=\"\")" +
      " AND (acquisitionMethod==(\"306489dd-0053-49ee-a068-c316444a8f55\"))" +
      " AND (vendorDetail.vendorAccount==(\"BRXXXXX-01\"))";
    doReturn(poLines).when(ordersService).getPoLinesByQuery(cqlString);
    doReturn(orders).when(ordersService).getPurchaseOrdersByIds(anyList());
    doReturn("test1").when(edifactMapper).convertForExport(any(), any(), any(), anyString());

    var exportConfig = getEdifactExportConfig(SAMPLE_EDI_ORDERS_EXPORT, List.of(PO_LINE_ID_1, craftedId));
    JobExecution jobExecution = testLauncher.startStep(MAP_TO_EDIFACT_STEP, getManualExecutionJobParameters(exportConfig), new ExecutionContext());

    Assertions.assertThat(jobExecution.getExitStatus()).isEqualTo(ExitStatus.COMPLETED);
    verify(ordersService).getPoLinesByQuery(cqlString);
  }

  @Test
  void testEdifactOrdersExportWithEmptyPoLineIdsKeepsAutomaticExportQuery() throws Exception {
    JobOperatorTestUtils testLauncher = createTestLauncher(edifactExportJob);
    String cqlString = "(purchaseOrder.workflowStatus==Open)" +
      " AND (purchaseOrder.vendor==d0fb5aa0-cdf1-11e8-a8d5-f2801f1b9fd1)" +
      " AND (cql.allRecords=1 NOT purchaseOrder.manualPo==true)" +
      " AND (automaticExport==true)" +
      " AND (cql.allRecords=1 NOT lastEDIExportDate=\"\")" +
      " AND (acquisitionMethod==(\"306489dd-0053-49ee-a068-c316444a8f55\"))" +
      " AND (vendorDetail.vendorAccount==(\"BRXXXXX-01\"))";
    doReturn(poLines).when(ordersService).getPoLinesByQuery(cqlString);
    doReturn(orders).when(ordersService).getPurchaseOrdersByIds(anyList());
    doReturn("test1").when(edifactMapper).convertForExport(any(), any(), any(), anyString());

    var exportConfig = getEdifactExportConfig(SAMPLE_EDI_ORDERS_EXPORT, List.of());
    JobExecution jobExecution = testLauncher.startStep(MAP_TO_EDIFACT_STEP, getJobParameters(exportConfig), new ExecutionContext());

    Assertions.assertThat(jobExecution.getExitStatus()).isEqualTo(ExitStatus.COMPLETED);
    verify(ordersService).getPoLinesByQuery(cqlString);
    verify(ordersService).getPurchaseOrdersByIds(anyList());
  }

  @Test
  void testEdifactOrdersExportWithoutManualExecutionIgnoresPoLineIds() throws Exception {
    JobOperatorTestUtils testLauncher = createTestLauncher(edifactExportJob);
    // Not a manual execution (scheduled run, POST /jobs): po line ids on the config are ignored, the automatic export filters apply
    String cqlString = "(purchaseOrder.workflowStatus==Open)" +
      " AND (purchaseOrder.vendor==d0fb5aa0-cdf1-11e8-a8d5-f2801f1b9fd1)" +
      " AND (cql.allRecords=1 NOT purchaseOrder.manualPo==true)" +
      " AND (automaticExport==true)" +
      " AND (cql.allRecords=1 NOT lastEDIExportDate=\"\")" +
      " AND (acquisitionMethod==(\"306489dd-0053-49ee-a068-c316444a8f55\"))" +
      " AND (vendorDetail.vendorAccount==(\"BRXXXXX-01\"))";
    doReturn(poLines).when(ordersService).getPoLinesByQuery(cqlString);
    doReturn(orders).when(ordersService).getPurchaseOrdersByIds(anyList());
    doReturn("test1").when(edifactMapper).convertForExport(any(), any(), any(), anyString());

    var exportConfig = getEdifactExportConfig(SAMPLE_EDI_ORDERS_EXPORT, List.of(PO_LINE_ID_1, PO_LINE_ID_2));
    JobExecution jobExecution = testLauncher.startStep(MAP_TO_EDIFACT_STEP, getJobParameters(exportConfig), new ExecutionContext());

    Assertions.assertThat(jobExecution.getExitStatus()).isEqualTo(ExitStatus.COMPLETED);
    verify(ordersService).getPoLinesByQuery(cqlString);
    verify(ordersService).getPurchaseOrdersByIds(anyList());
  }

  protected ObjectNode getEdifactExportConfig(String path, boolean isDefaultConfig) throws IOException {
    return getEdifactExportConfig(path).put("isDefaultConfig", isDefaultConfig);
  }

  protected ObjectNode getEdifactExportConfig(String path, List<String> poLineIds) throws IOException {
    var exportConfig = getEdifactExportConfig(path);
    var poLineIdsNode = exportConfig.putArray("poLineIds");
    poLineIds.forEach(poLineIdsNode::add);
    return exportConfig;
  }

}
