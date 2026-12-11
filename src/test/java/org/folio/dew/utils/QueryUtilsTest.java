package org.folio.dew.utils;

import static org.folio.dew.utils.QueryUtils.convertIdsToCqlQuery;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;

import java.util.List;

import org.junit.jupiter.api.Test;

class QueryUtilsTest {

  @Test
  void convertIdsToCqlQueryEnclosesIds() {
    var query = convertIdsToCqlQuery(List.of("id-1", "id-2"));
    assertThat(query, is("id==(\"id-1\" or \"id-2\")"));
  }

  @Test
  void convertIdsToCqlQueryMasksCraftedId() {
    // A crafted id (e.g. a claimPieceId or poLineId that was not validated as a UUID) must not change the
    // structure of the query: it is enclosed in quotes and the CQL special characters " and \ are masked,
    // so the parentheses and the "or" it contains stay inside a single quoted value.
    var query = convertIdsToCqlQuery(List.of("x\") or (cql.allRecords=1 or id==(\"y"));
    assertThat(query, is("id==(\"x\\\") or (cql.allRecords=1 or id==(\\\"y\")"));
  }
}
