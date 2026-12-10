package uk.gov.companieshouse.registeredemailaddressapi.unit.service;

import static java.lang.String.format;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static uk.gov.companieshouse.api.model.transaction.TransactionStatus.CLOSED;
import static uk.gov.companieshouse.api.model.transaction.TransactionStatus.OPEN;
import static uk.gov.companieshouse.registeredemailaddressapi.utils.Constants.FILING_KIND;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.function.Executable;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.companieshouse.api.model.transaction.Resource;
import uk.gov.companieshouse.api.model.transaction.Transaction;
import uk.gov.companieshouse.api.model.validationstatus.ValidationStatusResponse;
import uk.gov.companieshouse.registeredemailaddressapi.eligibility.EligibilityStatusCode;
import uk.gov.companieshouse.registeredemailaddressapi.exception.CompanyNotFoundException;
import uk.gov.companieshouse.registeredemailaddressapi.exception.EligibilityException;
import uk.gov.companieshouse.registeredemailaddressapi.exception.InvalidEmailAddressException;
import uk.gov.companieshouse.registeredemailaddressapi.exception.NotFoundException;
import uk.gov.companieshouse.registeredemailaddressapi.exception.ServiceException;
import uk.gov.companieshouse.registeredemailaddressapi.exception.SubmissionAlreadyExistsException;
import uk.gov.companieshouse.registeredemailaddressapi.exception.TransactionNotOpenException;
import uk.gov.companieshouse.registeredemailaddressapi.mapper.RegisteredEmailAddressMapper;
import uk.gov.companieshouse.registeredemailaddressapi.model.dao.RegisteredEmailAddressDAO;
import uk.gov.companieshouse.registeredemailaddressapi.model.dao.RegisteredEmailAddressData;
import uk.gov.companieshouse.registeredemailaddressapi.model.dto.RegisteredEmailAddressDTO;
import uk.gov.companieshouse.registeredemailaddressapi.model.dto.RegisteredEmailAddressResponseDTO;
import uk.gov.companieshouse.registeredemailaddressapi.model.dto.RegisteredEmailAddressResponseData;
import uk.gov.companieshouse.registeredemailaddressapi.repository.RegisteredEmailAddressRepository;
import uk.gov.companieshouse.registeredemailaddressapi.service.EligibilityService;
import uk.gov.companieshouse.registeredemailaddressapi.service.RegisteredEmailAddressService;
import uk.gov.companieshouse.registeredemailaddressapi.service.TransactionService;
import uk.gov.companieshouse.registeredemailaddressapi.service.ValidationService;

@ExtendWith(MockitoExtension.class)
class RegisteredEmailAddressServiceTest {

    private static final String COMPANY_NUMBER = "12345678";

    private static final String REQUEST_ID = UUID.randomUUID().toString();
    private static final String USER_ID = UUID.randomUUID().toString();
    private static final String SUBMISSION_ID = UUID.randomUUID().toString();
    private static final String TRANSACTION_ID = UUID.randomUUID().toString();

    @Mock
    private TransactionService transactionService;

    @Mock
    private RegisteredEmailAddressMapper registeredEmailAddressMapper;

    @Mock
    private RegisteredEmailAddressRepository registeredEmailAddressRepository;

    @Mock
    private ValidationService validationService;

    @Mock
    private EligibilityService eligibilityService;

    @InjectMocks
    private RegisteredEmailAddressService registeredEmailAddressService;

    @Captor
    private ArgumentCaptor<Transaction> transactionApiCaptor;

    @Test
    void testCreateRegisteredEmailAddressIsSuccessful()
            throws ServiceException, SubmissionAlreadyExistsException, CompanyNotFoundException, EligibilityException, InvalidEmailAddressException {
        // GIVEN

        Transaction transaction = buildTransaction();
        RegisteredEmailAddressDTO registeredEmailAddressDTO = buildRegisteredEmailAddressDTO();
        RegisteredEmailAddressResponseDTO registeredEmailAddressResponseDTO = buildRegisteredEmailAddressResponsesDTO();
        RegisteredEmailAddressDAO registeredEmailAddressDAO = buildRegisteredEmailAddressDAO();

        // WHEN

        when(eligibilityService.checkCompanyEligibility(transaction.getCompanyNumber())).thenReturn(true);

        when(registeredEmailAddressMapper.dtoToDao(any())).thenReturn(registeredEmailAddressDAO);
        when(registeredEmailAddressMapper.daoToDto(any())).thenReturn(registeredEmailAddressResponseDTO);
        when(registeredEmailAddressRepository.insert(registeredEmailAddressDAO)).thenReturn(registeredEmailAddressDAO);

        RegisteredEmailAddressResponseDTO response = registeredEmailAddressService.createRegisteredEmailAddress(transaction,
                registeredEmailAddressDTO,
                REQUEST_ID,
                USER_ID);

        // THEN

        assertEquals(SUBMISSION_ID, response.getId());

        verify(registeredEmailAddressMapper, times(1)).dtoToDao(any());
        verify(transactionService, times(1)).updateTransaction(transactionApiCaptor.capture(), any());

        String submissionUri = String.format("/transactions/%s/registered-email-address", transaction.getId());

        String expectedReference = String.format("UpdateRegisteredEmailAddressReference_%s", response.getId());
        Transaction transactionSent = transactionApiCaptor.getValue();
        assertEquals(expectedReference, transactionSent.getReference());
        assertEquals(submissionUri, transactionSent.getResources().get(submissionUri).getLinks().get("resource"));
        assertEquals(submissionUri + "/validation-status", transactionSent.getResources()
                .get(submissionUri).getLinks().get("validation_status"));

        verify(registeredEmailAddressMapper, times(1)).daoToDto(any());
    }

    @Test
    void testCreateRegisteredEmailAddressFailsTransactionAlreadyHasEmailAddress()
            throws ServiceException, CompanyNotFoundException, EligibilityException {
        // GIVEN

        Transaction transaction = buildTransaction();
        Resource resource = new Resource();
        resource.setKind(FILING_KIND);
        Map<String, Resource> resourceMap = new HashMap<>();
        resourceMap.put("test", resource);
        transaction.setResources(resourceMap);

        RegisteredEmailAddressDTO registeredEmailAddressDTO = buildRegisteredEmailAddressDTO();

        when(eligibilityService.checkCompanyEligibility(transaction.getCompanyNumber())).thenReturn(true);

        // WHEN

        Executable actual = () -> registeredEmailAddressService.createRegisteredEmailAddress(transaction,
                registeredEmailAddressDTO,
                REQUEST_ID,
                USER_ID);

        // THEN

        Exception exception = assertThrows(Exception.class, actual);
        assertEquals(SubmissionAlreadyExistsException.class, exception.getClass());
        assertEquals(exception.getMessage(),
                String.format("Transaction id: %s has an existing Registered Email Address submission",
                        TRANSACTION_ID));

    }

    @Test
    void testCreateRegisteredEmailAddressFailsCompanyNotElegibleForService()
            throws ServiceException, CompanyNotFoundException, EligibilityException {
        // GIVEN

        Transaction transaction = buildTransaction();

        RegisteredEmailAddressDTO registeredEmailAddressDTO = buildRegisteredEmailAddressDTO();

        String message = String.format("Company Type validation Should Use failed for: %s", transaction.getCompanyNumber());

        when(eligibilityService.checkCompanyEligibility(transaction.getCompanyNumber())).thenThrow(
                new EligibilityException(EligibilityStatusCode.INVALID_COMPANY_TYPE, message));

        // WHEN

        Executable actual = () -> registeredEmailAddressService.createRegisteredEmailAddress(transaction,
                registeredEmailAddressDTO,
                REQUEST_ID,
                USER_ID);

        // THEN

        Exception exception = assertThrows(EligibilityException.class, actual);

        String expectedMessage = String.format("Transaction id: %s; %s", transaction.getId(), message);

        assertEquals(expectedMessage, exception.getMessage());
    }

    @Test
    void testCreateRegisteredEmailAddressFailsCompanyNotFound()
            throws ServiceException, CompanyNotFoundException, EligibilityException {
        // GIVEN

        Transaction transaction = buildTransaction();

        RegisteredEmailAddressDTO registeredEmailAddressDTO = buildRegisteredEmailAddressDTO();

        when(eligibilityService.checkCompanyEligibility(transaction.getCompanyNumber())).thenThrow(
                CompanyNotFoundException.class);

        // WHEN

        Executable actual = () -> registeredEmailAddressService.createRegisteredEmailAddress(transaction,
                registeredEmailAddressDTO,
                REQUEST_ID,
                USER_ID);

        // THEN

        assertThrows(CompanyNotFoundException.class, actual);
    }

    @Test
    void testUpdateRegisteredEmailAddressIsSuccessful()
            throws ServiceException, NotFoundException, TransactionNotOpenException, CompanyNotFoundException, EligibilityException, InvalidEmailAddressException {
        // GIVEN

        Transaction transaction = buildTransaction();
        transaction.setStatus(OPEN);

        String newEmail = "Update@Test.com";

        RegisteredEmailAddressDAO registeredEmailAddressDAO = buildRegisteredEmailAddressDAO();
        RegisteredEmailAddressDTO registeredEmailAddressDTO = buildRegisteredEmailAddressDTO();

        RegisteredEmailAddressResponseDTO registeredEmailAddressResponseDTO = buildRegisteredEmailAddressResponsesDTO();
        registeredEmailAddressResponseDTO.getData().setRegisteredEmailAddress(newEmail);

        registeredEmailAddressDAO.setUpdatedAt(LocalDateTime.now());
        registeredEmailAddressDAO.getData().setRegisteredEmailAddress(newEmail);
        registeredEmailAddressDAO.getData().setAcceptAppropriateEmailAddressStatement(false);

        // WHEN

        when(registeredEmailAddressRepository.findByTransactionId(transaction.getId())).thenReturn(registeredEmailAddressDAO);
        when(registeredEmailAddressRepository.save(registeredEmailAddressDAO)).thenReturn(registeredEmailAddressDAO);
        when(registeredEmailAddressMapper.daoToDto(any())).thenReturn(registeredEmailAddressResponseDTO);

        RegisteredEmailAddressResponseDTO response = registeredEmailAddressService.updateRegisteredEmailAddress(transaction,
                registeredEmailAddressDTO,
                REQUEST_ID,
                USER_ID);

        // THEN

        assertEquals(SUBMISSION_ID, response.getId());
        assertEquals(newEmail, response.getData().getRegisteredEmailAddress());

        verify(registeredEmailAddressMapper, times(1)).daoToDto(any());
    }

    @Test
    void testUpdateRegisteredEmailAddressFailsTransactionClosed() {
        Transaction transaction = buildTransaction();
        transaction.setStatus(CLOSED);

        Executable actual = () -> registeredEmailAddressService.updateRegisteredEmailAddress(transaction,
                buildRegisteredEmailAddressDTO(),
                REQUEST_ID,
                USER_ID);
        Exception exception = assertThrows(Exception.class, actual);
        assertEquals(TransactionNotOpenException.class, exception.getClass());
        assertEquals(exception.getMessage(),
                format("Transaction %s can only be edited when status is %s ",
                        transaction.getId(), OPEN));
    }

    @Test
    void testUpdateRegisteredEmailAddressFailsInvalidTransaction() {
        Transaction transaction = new Transaction();
        Executable actual = () -> registeredEmailAddressService.updateRegisteredEmailAddress(transaction,
                buildRegisteredEmailAddressDTO(),
                REQUEST_ID,
                USER_ID);
        Exception exception = assertThrows(Exception.class, actual);
        assertEquals(ServiceException.class, exception.getClass());
        assertEquals(exception.getMessage(), format("Transaction %s invalid", "null"));
    }

    @Test
    void testUpdateRegisteredEmailAddressFailsCompanyNotElegibleForService()
            throws ServiceException, CompanyNotFoundException, EligibilityException {
        // GIVEN

        Transaction transaction = new Transaction();
        transaction.setId(TRANSACTION_ID);
        transaction.setStatus(OPEN);

        String message = String.format("Company Type validation Should Use failed for: %s", transaction.getCompanyNumber());

        when(eligibilityService.checkCompanyEligibility(transaction.getCompanyNumber())).thenThrow(
                new EligibilityException(EligibilityStatusCode.INVALID_COMPANY_TYPE, message));

        // WHEN

        Executable actual = () -> registeredEmailAddressService.updateRegisteredEmailAddress(transaction,
                buildRegisteredEmailAddressDTO(),
                REQUEST_ID,
                USER_ID);

        // THEN

        Exception exception = assertThrows(EligibilityException.class, actual);

        String expectedMessage = String.format("Transaction id: %s; %s", transaction.getId(), message);

        assertEquals(expectedMessage, exception.getMessage());
    }

    @Test
    void testUpdateRegisteredEmailAddressFailsCompanyNotFound()
            throws ServiceException, CompanyNotFoundException, EligibilityException {
        // GIVEN

        Transaction transaction = new Transaction();
        transaction.setId(TRANSACTION_ID);
        transaction.setStatus(OPEN);

        when(eligibilityService.checkCompanyEligibility(transaction.getCompanyNumber())).thenThrow(
                CompanyNotFoundException.class);

        // WHEN
        Executable actual = () -> registeredEmailAddressService.updateRegisteredEmailAddress(transaction,
                buildRegisteredEmailAddressDTO(),
                REQUEST_ID,
                USER_ID);

        // THEN

        assertThrows(CompanyNotFoundException.class, actual);
    }

    @Test
    void getValidationStatusIsSuccessful() throws NotFoundException {
        RegisteredEmailAddressDAO registeredEmailAddressDAO = buildRegisteredEmailAddressDAO();
        ValidationStatusResponse validationStatusResponse = new ValidationStatusResponse();
        validationStatusResponse.setValid(true);

        when(registeredEmailAddressRepository.findByTransactionId(TRANSACTION_ID))
                .thenReturn(registeredEmailAddressDAO);
        when(validationService.validateRegisteredEmailAddress(registeredEmailAddressDAO, REQUEST_ID))
                .thenReturn(validationStatusResponse);

        ValidationStatusResponse response = registeredEmailAddressService
                .getValidationStatus(TRANSACTION_ID, REQUEST_ID);

        assertTrue(response.isValid());
        assertNull(response.getValidationStatusError());

        verify(registeredEmailAddressRepository, times(1))
                .findByTransactionId(TRANSACTION_ID);
        verify(validationService, times(1))
                .validateRegisteredEmailAddress(registeredEmailAddressDAO, REQUEST_ID);
    }

    @Test
    void getValidationStatusIsUnSuccessful() {
        when(registeredEmailAddressRepository.findByTransactionId(TRANSACTION_ID))
                .thenThrow(new NullPointerException());

        Executable actual = () -> registeredEmailAddressService.getValidationStatus(TRANSACTION_ID, REQUEST_ID);
        Exception ex = assertThrows(Exception.class, actual);
        assertEquals(NotFoundException.class, ex.getClass());
        assertEquals(String.format("Registered Email Address for TransactionId : %s Not Found", TRANSACTION_ID), ex.getMessage());

        verify(registeredEmailAddressRepository, times(1)).findByTransactionId(TRANSACTION_ID);
        verify(validationService, times(0)).validateRegisteredEmailAddress(any(), any());

    }

    @Test
    void getRegisteredEmailAddressIsSuccessful() throws NotFoundException {
        RegisteredEmailAddressDAO registeredEmailAddressDAO = buildRegisteredEmailAddressDAO();
        RegisteredEmailAddressResponseDTO registeredEmailAddressResponseDTO = buildRegisteredEmailAddressResponsesDTO();
        ValidationStatusResponse validationStatusResponse = new ValidationStatusResponse();
        validationStatusResponse.setValid(true);

        when(registeredEmailAddressRepository.findByTransactionId(TRANSACTION_ID))
                .thenReturn(registeredEmailAddressDAO);
        when(registeredEmailAddressMapper.daoToDto(any())).thenReturn(registeredEmailAddressResponseDTO);

        RegisteredEmailAddressResponseDTO response = registeredEmailAddressService
                .getRegisteredEmailAddress(TRANSACTION_ID, REQUEST_ID);

        assertEquals("test@Test.com", response.getData().getRegisteredEmailAddress());

        verify(registeredEmailAddressRepository).findByTransactionId(TRANSACTION_ID);
    }

    @Test
    void getRegisteredEmailAddressIsUnSuccessfulREANotCreated() {
        when(registeredEmailAddressRepository.findByTransactionId(TRANSACTION_ID))
                .thenReturn(null);

        Executable actual = () -> registeredEmailAddressService.getRegisteredEmailAddress(TRANSACTION_ID, REQUEST_ID);
        Exception exception = assertThrows(Exception.class, actual);
        assertEquals(NotFoundException.class, exception.getClass());
        assertEquals(format("Registered Email Address for TransactionId : %s Not Found", TRANSACTION_ID), exception.getMessage());

        verify(registeredEmailAddressRepository, times(1)).findByTransactionId(TRANSACTION_ID);
    }

    private Transaction buildTransaction() {
        Transaction transaction = new Transaction();
        transaction.setId(TRANSACTION_ID);
        transaction.setCompanyNumber(COMPANY_NUMBER);
        return transaction;
    }

    private RegisteredEmailAddressDTO buildRegisteredEmailAddressDTO() {
        RegisteredEmailAddressDTO registeredEmailAddressDTO = new RegisteredEmailAddressDTO();
        registeredEmailAddressDTO.setRegisteredEmailAddress("test@Test.com");
        registeredEmailAddressDTO.setAcceptAppropriateEmailAddressStatement(true);
        return registeredEmailAddressDTO;
    }

    private RegisteredEmailAddressDAO buildRegisteredEmailAddressDAO() {
        RegisteredEmailAddressData registeredEmailAddressData = new RegisteredEmailAddressData();
        registeredEmailAddressData.setRegisteredEmailAddress("test@Test.com");
        registeredEmailAddressData.setAcceptAppropriateEmailAddressStatement(false);
        RegisteredEmailAddressDAO registeredEmailAddressDAO = new RegisteredEmailAddressDAO();
        registeredEmailAddressDAO.setData(registeredEmailAddressData);
        registeredEmailAddressDAO.setId(SUBMISSION_ID);
        registeredEmailAddressDAO.setTransactionId(TRANSACTION_ID);
        return registeredEmailAddressDAO;
    }

    private RegisteredEmailAddressResponseDTO buildRegisteredEmailAddressResponsesDTO() {
        RegisteredEmailAddressResponseData registeredEmailAddressData = new RegisteredEmailAddressResponseData();
        registeredEmailAddressData.setRegisteredEmailAddress("test@Test.com");
        RegisteredEmailAddressResponseDTO registeredEmailAddressResponseDTO = new RegisteredEmailAddressResponseDTO();
        registeredEmailAddressResponseDTO.setData(registeredEmailAddressData);
        registeredEmailAddressResponseDTO.setId(SUBMISSION_ID);
        return registeredEmailAddressResponseDTO;
    }

}
