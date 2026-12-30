package com.retail.pim.dam.application.services;

/** Private object storage, without public URLs or caller-provided filenames. */
public interface PrivatePngObjects {
    void put(String key, byte[] bytes);
    byte[] get(String key);
    void delete(String key);
}
