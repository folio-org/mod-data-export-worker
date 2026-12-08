package org.folio.dew.batch.acquisitions.jobs;

import static org.folio.dew.batch.acquisitions.utils.ExportConfigFields.ACCOUNT_NO_LIST;
import static org.folio.dew.batch.acquisitions.utils.ExportConfigFields.LIB_EDI_CODE;
import static org.folio.dew.batch.acquisitions.utils.ExportConfigFields.LIB_EDI_TYPE;
import static org.folio.dew.batch.acquisitions.utils.ExportConfigFields.VENDOR_EDI_CODE;
import static org.folio.dew.batch.acquisitions.utils.ExportConfigFields.VENDOR_EDI_TYPE;
import static org.folio.dew.batch.acquisitions.utils.ExportUtils.validateField;
import static org.folio.dew.domain.dto.JobParameterNames.MANUAL_EXECUTION;
import static org.folio.dew.domain.dto.VendorEdiOrdersExportConfig.FileFormatEnum.EDI;
import static org.folio.dew.utils.QueryUtils.combineCqlExpressions;
import static org.folio.dew.utils.QueryUtils.ID;
import static org.folio.dew.utils.QueryUtils.convertFieldListToEnclosedCqlQuery;
import static org.folio.dew.utils.QueryUtils.getCqlExpressionForFieldNullValue;
import static org.folio.dew.utils.QueryUtils.negateQuery;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.folio.dew.batch.acquisitions.mapper.ExportResourceMapper;
import org.folio.dew.batch.acquisitions.services.OrdersService;
import org.folio.dew.batch.acquisitions.services.OrganizationsService;
import org.folio.dew.client.DataExportSpringClient;
import org.folio.dew.domain.dto.ExportConfigCollection;
import org.folio.dew.domain.dto.ExportType;
import org.folio.dew.domain.dto.VendorEdiOrdersExportConfig;
import org.folio.dew.domain.dto.acquisitions.edifact.ExportHolder;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.ObjectMapper;

import lombok.extern.log4j.Log4j2;

@Component
@StepScope
@Log4j2
public class MapToEdifactOrdersTasklet extends MapToEdifactTasklet {

  private final DataExportSpringClient dataExportSpringClient;
  private final ExportResourceMapper edifactMapper;
  private final ExportResourceMapper orderCsvMapper;

  public MapToEdifactOrdersTasklet(ObjectMapper ediObjectMapper, OrganizationsService organizationsService, OrdersService ordersService,
                                   DataExportSpringClient dataExportSpringClient, ExportResourceMapper edifactMapper,
                                   ExportResourceMapper orderCsvMapper) {
    super(ediObjectMapper, organizationsService, ordersService);
    this.dataExportSpringClient = dataExportSpringClient;
    this.edifactMapper = edifactMapper;
    this.orderCsvMapper = orderCsvMapper;
  }

  @Override
  protected List<String> getExportConfigMissingFields(VendorEdiOrdersExportConfig ediOrdersExportConfig) {
    List<String> missingFields = new ArrayList<>();
    if (ediOrdersExportConfig.getFileFormat() == EDI) {
      var ediConfig = ediOrdersExportConfig.getEdiConfig();
      validateField(LIB_EDI_TYPE.getName(), ediConfig.getLibEdiType(), Objects::nonNull, missingFields);
      validateField(LIB_EDI_CODE.getName(), ediConfig.getLibEdiCode(), StringUtils::isNotBlank, missingFields);
      validateField(VENDOR_EDI_TYPE.getName(), ediConfig.getVendorEdiType(), Objects::nonNull, missingFields);
      validateField(VENDOR_EDI_CODE.getName(), ediConfig.getVendorEdiCode(), StringUtils::isNotBlank, missingFields);
      if (!Boolean.TRUE.equals(ediOrdersExportConfig.getIsDefaultConfig())) {
        validateField(ACCOUNT_NO_LIST.getName(), ediConfig.getAccountNoList(), CollectionUtils::isNotEmpty, missingFields);
      }
    }
    return missingFields;
  }

  @Override
  protected ExportHolder buildEdifactExportHolder(VendorEdiOrdersExportConfig ediExportConfig, Map<String, Object> jobParameters) {
    var poLineQuery = getPoLineQuery(ediExportConfig, isManualExecution(jobParameters));
    var compOrders = getCompositeOrders(poLineQuery);
    return new ExportHolder(compOrders, List.of());
  }

  @Override
  protected ExportResourceMapper getExportResourceMapper(VendorEdiOrdersExportConfig ediOrdersExportConfig) {
    return switch (ediOrdersExportConfig.getFileFormat()) {
      case EDI -> edifactMapper;
      case CSV -> orderCsvMapper;
    };
  }

  protected String getPoLineQuery(VendorEdiOrdersExportConfig ediConfig, boolean isManualExecution) {
    var acqMethods = ediConfig.getEdiConfig().getDefaultAcquisitionMethods();

    var resultQuery = combineCqlExpressions("AND",
      // Order filters
      "purchaseOrder.workflowStatus==Open", // order status is Open
      "purchaseOrder.vendor==%s".formatted(ediConfig.getVendorId()), // vendor id matches
      isManualExecution ? "" : negateQuery("purchaseOrder.manualPo==true"), // not a manual order

      // Order line filters
      isManualExecution ? convertFieldListToEnclosedCqlQuery(ediConfig.getPoLineIds(), ID, true) : "", // line explicitly requested for export
      isManualExecution ? "" : "automaticExport==true", // line with automatic export
      getCqlExpressionForFieldNullValue("lastEDIExportDate"), // has not been exported yet
      convertFieldListToEnclosedCqlQuery(acqMethods, "acquisitionMethod", true), // acquisitionMethod in default list
      getVendorAccountFilter(ediConfig) // vendor account no filter
    );
    log.info("getPoLineQuery:: Fetching purchase order lines with query: {}", resultQuery);
    return resultQuery;
  }

  /**
   * Manual execution: a user ran the export configuration for explicitly provided po line ids
   * (mod-data-export-spring {@code POST /configs/{id}/execute}), so the automatic export flags are ignored,
   * while all other filters of the export configuration still apply.
   * Without the {@code manualExecution} job parameter (scheduled run, {@code POST /jobs}) po line ids are ignored.
   */
  private static boolean isManualExecution(Map<String, Object> jobParameters) {
    return Boolean.TRUE.toString().equals(jobParameters.get(MANUAL_EXECUTION));
  }

  private String getVendorAccountFilter(VendorEdiOrdersExportConfig ediConfig) {
    if (Boolean.TRUE.equals(ediConfig.getIsDefaultConfig())) {
      var configQuery = "configName==%s_%s*".formatted(ExportType.EDIFACT_ORDERS_EXPORT, ediConfig.getVendorId());
      var configs = dataExportSpringClient.getExportConfigs(configQuery);
      var accounts = extractAllAccountNoLists(configs);
      return configs.getTotalRecords() > 1 && !accounts.isEmpty()
        ? negateQuery(convertFieldListToEnclosedCqlQuery(accounts, "vendorDetail.vendorAccount", true))
        : "";
    }
    var accountNoList = ediConfig.getEdiConfig().getAccountNoList();
    return CollectionUtils.isEmpty(accountNoList)
      ? ""
      : convertFieldListToEnclosedCqlQuery(accountNoList, "vendorDetail.vendorAccount", true);
  }

  /**
   * Account numbers of the vendor's non-default integrations. Default integrations are skipped:
   * an account number list left over from before an integration was switched to default is hidden in the UI
   * but still stored, and would otherwise exclude the default integration's own po lines.
   */
  private Set<String> extractAllAccountNoLists(ExportConfigCollection configs) {
    return configs.getConfigs().stream()
      .map(config -> config.getExportTypeSpecificParameters().getVendorEdiOrdersExportConfig())
      .filter(config -> !Boolean.TRUE.equals(config.getIsDefaultConfig()))
      .map(VendorEdiOrdersExportConfig::getEdiConfig)
      .map(config -> Objects.nonNull(config) && CollectionUtils.isNotEmpty(config.getAccountNoList())
        ? config.getAccountNoList()
        : List.<String>of())
      .flatMap(Collection::stream)
      .collect(Collectors.toSet());
  }

}
