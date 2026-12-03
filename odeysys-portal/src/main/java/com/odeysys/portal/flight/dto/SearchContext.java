package com.odeysys.portal.flight.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

public record SearchContext(@JsonInclude(JsonInclude.Include.NON_EMPTY) String cabinClassMessage,
                            String projectName, String timeLogs) {
}
