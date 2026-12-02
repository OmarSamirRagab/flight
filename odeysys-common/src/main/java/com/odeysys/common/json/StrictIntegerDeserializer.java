package com.odeysys.common.json;

import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

/**
 * Accepts only a JSON whole number (or null). Jackson's default truncates decimals (1.7 -> 1) and coerces strings
 * ("5" -> 5); this rejects them so the request fails with 400 naming the field (GlobalApiExceptionHandler).
 * Use with {@code @JsonDeserialize(using = StrictIntegerDeserializer.class)}, or {@code contentUsing} on a list.
 */
public class StrictIntegerDeserializer extends ValueDeserializer<Integer> {

    public static final String WHOLE_NUMBER_REQUIRED = "Must be a whole number.";

    @Override
    public Integer deserialize(JsonParser parser, DeserializationContext context) {
        if (parser.currentToken() == JsonToken.VALUE_NUMBER_INT) {
            return parser.getIntValue();
        }
        return context.reportInputMismatch(Integer.class, WHOLE_NUMBER_REQUIRED);
    }

    /** The JSON path of the refused value, e.g. {@code suppliers[0].credentialIds[1]}. */
    public static String fieldPath(JacksonException exception) {
        StringBuilder path = new StringBuilder();
        for (JacksonException.Reference reference : exception.getPath()) {
            if (reference.getPropertyName() != null) {
                path.append(path.isEmpty() ? "" : ".").append(reference.getPropertyName());
            } else if (reference.getIndex() >= 0) {
                path.append('[').append(reference.getIndex()).append(']');
            }
        }
        return path.toString();
    }
}
