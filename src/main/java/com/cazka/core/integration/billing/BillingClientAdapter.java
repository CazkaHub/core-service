package com.cazka.core.integration.billing;

import com.cazka.core.common.error.CoreException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

@Slf4j
@Component
@RequiredArgsConstructor
public class BillingClientAdapter implements BillingPort {

    @Qualifier("billingRestClient")
    private final RestClient billingRestClient;

    @Override
    public ActiveTariffDto getActiveTariff() {
        try {
            ActiveTariffDto res =
                    billingRestClient
                            .get()
                            .uri("/internal/v1/tariffs/active")
                            .retrieve()
                            .body(ActiveTariffDto.class);
            if (res == null) {
                throw new CoreException(
                        "ERR_TARIFF_UNAVAILABLE",
                        "Konfigurasi tarif aktif tidak tersedia",
                        HttpStatus.SERVICE_UNAVAILABLE);
            }
            return res;
        } catch (HttpClientErrorException.NotFound ex) {
            throw new CoreException(
                    "ERR_ACTIVE_TARIFF_NOT_FOUND",
                    "Konfigurasi tarif aktif belum tersedia",
                    HttpStatus.SERVICE_UNAVAILABLE);
        } catch (CoreException ex) {
            throw ex;
        } catch (Exception ex) {
            log.error(
                    "Failed fetching active tariff from Billing Service: error={}",
                    ex.getMessage());
            throw new CoreException(
                    "ERR_TARIFF_UNAVAILABLE",
                    "Gagal mengambil tarif aktif dari Billing Service",
                    HttpStatus.BAD_GATEWAY);
        }
    }

    @Override
    public BillCalculationDto calculateBill(CalculateBillCommand command) {
        try {
            BillCalculationDto res =
                    billingRestClient
                            .post()
                            .uri("/internal/v1/billing/calculate")
                            .contentType(MediaType.APPLICATION_JSON)
                            .body(command)
                            .retrieve()
                            .body(BillCalculationDto.class);
            if (res == null) {
                throw new CoreException(
                        "ERR_BILLING_CALCULATION_FAILED",
                        "Hasil kalkulasi tagihan kosong",
                        HttpStatus.BAD_GATEWAY);
            }
            return res;
        } catch (HttpClientErrorException.NotFound ex) {
            throw new CoreException(
                    "ERR_TARIFF_NOT_FOUND",
                    "Konfigurasi tarif sesi tidak ditemukan",
                    HttpStatus.BAD_GATEWAY);
        } catch (CoreException ex) {
            throw ex;
        } catch (Exception ex) {
            log.error(
                    "Failed calculating bill in Billing Service: sessionId={}, tariffId={}, error={}",
                    command.getSessionId(),
                    command.getTariffId(),
                    ex.getMessage());
            throw new CoreException(
                    "ERR_BILLING_CALCULATION_FAILED",
                    "Gagal menghitung tagihan di Billing Service",
                    HttpStatus.BAD_GATEWAY);
        }
    }
}
