package com.collector.annonces_service.stockage;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * Stockage S3 isole, en memoire, pour les tests d'integration. Permet de simuler des pannes
 * du depot ou de la suppression, d'intervenir juste apres un depot ou juste avant une suppression,
 * et compte les suppressions demandees pour chaque cle.
 */
public class StockagePhotosMemoire implements StockagePhotos {

    private final Map<String, byte[]> objets = new ConcurrentHashMap<>();
    private volatile boolean echecDepot;
    private volatile boolean echecSuppression;
    private volatile Consumer<String> apresDepot = cle -> { };
    private volatile Consumer<String> avantSuppression = cle -> { };
    private final Map<String, AtomicInteger> suppressions = new ConcurrentHashMap<>();

    @Override
    public boolean disponible() {
        return true;
    }

    @Override
    public void deposer(String cle, byte[] contenu, String typeMime) {
        if (echecDepot) {
            throw new StockageIndisponibleException("Depot de la photo impossible");
        }
        objets.put(cle, contenu.clone());
        apresDepot.accept(cle);
    }

    @Override
    public InputStream lire(String cle) {
        byte[] contenu = objets.get(cle);
        if (contenu == null) {
            throw new ObjetIntrouvableException(cle);
        }
        return new ByteArrayInputStream(contenu);
    }

    @Override
    public void supprimer(String cle) {
        avantSuppression.accept(cle);
        suppressions.computeIfAbsent(cle, c -> new AtomicInteger()).incrementAndGet();
        if (echecSuppression) {
            throw new StockageIndisponibleException("Suppression de la photo impossible");
        }
        objets.remove(cle);
    }

    public Set<String> cles() {
        return Set.copyOf(objets.keySet());
    }

    public byte[] contenu(String cle) {
        return objets.get(cle);
    }

    public void echecDepot(boolean echec) {
        this.echecDepot = echec;
    }

    public void echecSuppression(boolean echec) {
        this.echecSuppression = echec;
    }

    public void apresDepot(Consumer<String> action) {
        this.apresDepot = action;
    }

    /** Action executee au debut de chaque suppression, dans le thread appelant. */
    public void avantSuppression(Consumer<String> action) {
        this.avantSuppression = action;
    }

    /** Nombre de suppressions demandees pour cette cle, reussies ou non. */
    public int suppressions(String cle) {
        AtomicInteger nombre = suppressions.get(cle);
        return nombre == null ? 0 : nombre.get();
    }

    /** Depose directement un objet, sans passer par le service (preparation d'un test). */
    public void ajouter(String cle) {
        objets.put(cle, new byte[] {1});
    }

    /** Remet le stockage dans son etat initial (entre deux tests). */
    public void reinitialiser() {
        objets.clear();
        echecDepot = false;
        echecSuppression = false;
        apresDepot = cle -> { };
        avantSuppression = cle -> { };
        suppressions.clear();
    }
}
