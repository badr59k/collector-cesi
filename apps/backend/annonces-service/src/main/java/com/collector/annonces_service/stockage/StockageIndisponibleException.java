package com.collector.annonces_service.stockage;

/** Le stockage des photos n'est pas configure ou ne repond pas (aucun detail technique expose). */
public class StockageIndisponibleException extends RuntimeException {

    public StockageIndisponibleException(String message) {
        super(message);
    }

    public StockageIndisponibleException(String message, Throwable cause) {
        super(message, cause);
    }
}
