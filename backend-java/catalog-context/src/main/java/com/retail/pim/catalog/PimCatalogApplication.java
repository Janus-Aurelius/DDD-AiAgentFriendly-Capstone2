package com.retail.pim.catalog;

/** Direct Catalog startup is disabled during recovery. */
public final class PimCatalogApplication {

    private PimCatalogApplication() {
    }

    public static void main(String[] args) {
        throw new IllegalStateException("Direct Catalog startup is disabled. Use the pim-bootstrap recovery runtime.");
    }
}
