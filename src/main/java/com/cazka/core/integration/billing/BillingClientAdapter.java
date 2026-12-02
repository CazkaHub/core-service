package com.cazka.core.integration.billing;

import com.cazka.core.common.error.CoreException;
import com.cazka.core.config.CoreProperties;
import java.time.Duration;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

@Component
public class BillingClientAdapter implements BillingPort {

    private final RestClient restClient;

    public BillingClientAdapter(CoreProperties properties) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(
                Duration.ofMillis(properties.getCore().getHttpConnectTimeoutMs()));
        factory.setReadTimeout(Duration.ofMillis(properties.getCore().getHttpReadTimeoutMs()));
        this.restClient =
                RestClient.builder()
                        .baseUrl(properties.getCore().getBillingServiceBaseUrl())
                        .requestFactory(factory)
                        .build();
    }

    @Override
    public ActiveTariffDto getActiveTariff() {
        try {
            RestClient.RequestHeadersSpec<?> req =
                    restClient.get().uri("/internal/v1/tariffs/active");
            String requestId = MDC.get("requestId");
            if (requestId != null && !requestId.isBlank()) {
                req = req.header("X-Request-Id", requestId);
            }
            ActiveTariffDto res = req.retrieve().body(ActiveTariffDto.class);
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
            throw new CoreException(
                    "ERR_TARIFF_UNAVAILABLE",
                    "Gagal mengambil tarif aktif dari Billing Service",
                    HttpStatus.BAD_GATEWAY);
        }
    }

    @Override
    public BillCalculationDto calculateBill(CalculateBillCommand command) {
        try {
            RestClient.RequestBodySpec req =
                    restClient
                            .post()
                            .uri("/internal/v1/billing/calculate")
                            .contentType(MediaType.APPLICATION_JSON);
            String requestId = MDC.get("requestId");
            if (requestId != null && !requestId.isBlank()) {
                req = req.header("X-Request-Id", requestId);
            }
            BillCalculationDto res = req.body(command).retrieve().body(BillCalculationDto.class);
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
            throw new CoreException(
                    "ERR_BILLING_CALCULATION_FAILED",
                    "Gagal menghitung tagihan di Billing Service",
                    HttpStatus.BAD_GATEWAY);
        }
    }
}
