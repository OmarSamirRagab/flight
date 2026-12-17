/**
 * Supplier-neutral connector interfaces (SPI). Implementations are Spring beans in an optional module (the direct GDS
 * connectors live in odeysys-gds); services inject them as a {@code List} or {@code ObjectProvider} and answer
 * "not available" when no bean supports the supplier of a booking. Nothing here may refer to an implementation.
 */
package com.odeysys.common.connector;
