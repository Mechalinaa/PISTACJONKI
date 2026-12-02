package pl.smartapp.backend.transit;

import pl.smartapp.backend.transit.TransitModels.TransitPlace;

import java.util.Optional;

/** Adres tekstowy -> punkt w Trójmieście. Pusty wynik = nie znaleziono (albo geokoder wyłączony / niedostępny). */
@FunctionalInterface
public interface Geocoder {

    Optional<TransitPlace> geocode(String query);
}
