package com.odeysys.portal.lookup.controller;

import com.odeysys.portal.lookup.dto.AirlineDto;
import com.odeysys.portal.lookup.dto.MessageDto;
import com.odeysys.portal.lookup.dto.ResultDto;
import com.odeysys.portal.lookup.dto.SettingDto;
import com.odeysys.portal.lookup.service.LookupService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Lookup endpoints; same paths as legacy {@code CountryControllerV2}, {@code StateControllerV2},
 * {@code CityControllerV2}, {@code AirlineControllerV2}, {@code TermsConditionsControllerV2} and
 * {@code SettingsControllerV2}. Country, state and city are public (registration form).
 */
@RestController
@RequiredArgsConstructor
public class LookupController {

    private final LookupService lookupService;

    @GetMapping("/v2/country")
    public List<ResultDto> countries() {
        return lookupService.countries();
    }

    @GetMapping("/v2/state")
    public List<ResultDto> states(@RequestParam Integer countryId) {
        return lookupService.states(countryId);
    }

    @GetMapping("/v2/city")
    public List<ResultDto> cities(@RequestParam Integer stateId) {
        return lookupService.cities(stateId);
    }

    @GetMapping("/v2/airline")
    public List<AirlineDto> airlines() {
        return lookupService.airlines();
    }

    /** Legacy answers an unknown supplier with 400 and the reason in {@code message}. */
    @GetMapping("/v2/terms-conditions/flightTerms")
    public ResponseEntity<MessageDto> flightTerms(@RequestParam(required = false) String supplierName,
                                                  @RequestParam(defaultValue = "3") int pageType) {
        try {
            return ResponseEntity.ok(new MessageDto(lookupService.flightTerms(supplierName, pageType)));
        } catch (LookupService.UnknownSupplierException e) {
            return ResponseEntity.badRequest().body(new MessageDto(e.getMessage()));
        }
    }

    @GetMapping("/v2/settings/{actionKey}")
    public SettingDto setting(@PathVariable String actionKey) {
        return lookupService.setting(actionKey);
    }
}
