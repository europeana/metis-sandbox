package eu.europeana.metis.sandbox.service.workflow;

import eu.europeana.metis.transformation.service.EuropeanaGeneratedIdsMap;
import eu.europeana.metis.transformation.service.EuropeanaIdCreator;
import eu.europeana.metis.transformation.service.EuropeanaIdException;
import org.springframework.stereotype.Service;

/**
 * Generates record identifiers before external validation.
 */
@Service
public class DatasetAdministrationService {

  /**
   * Generates the europeana ids for the record.
   *
   * @param recordData the external EDM record
   * @param datasetId the dataset identifier
   * @return the source ProvidedCHO identifier and the Europeana identifier
   * @throws EuropeanaIdException if the identifiers cannot be generated
   */
  public EuropeanaGeneratedIdsMap generateRecordIdentifiers(String recordData, String datasetId) throws EuropeanaIdException {
    return new EuropeanaIdCreator().constructEuropeanaId(recordData, datasetId);
  }
}
