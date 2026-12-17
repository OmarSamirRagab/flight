/**
 * Direct GDS suppliers: one sub-package per supplier ({@code galileo}, later {@code sabre}, {@code amadeus},
 * {@code airblue}); code they share lives here. Each connector is a Spring bean implementing an interface of
 * {@code com.odeysys.common.connector}; the services of odeysys-common and the portal find connectors only through
 * those interfaces and answer "not available" when none supports a supplier. Nothing outside this module may refer to
 * this package (see {@code NoGdsReferenceTest} in odeysys-common and odeysys-portal).
 */
package com.odeysys.gds;
