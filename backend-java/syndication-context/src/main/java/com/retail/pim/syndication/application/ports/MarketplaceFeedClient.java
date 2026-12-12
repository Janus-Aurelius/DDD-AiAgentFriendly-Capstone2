package com.retail.pim.syndication.application.ports;

import java.util.Map;

/**
 * Output Port for pushing product listing feeds to external marketplaces (e.g. Amazon SP-API).
 */
public interface MarketplaceFeedClient {

    boolean pushListingFeed(String sellerId, Map<String, Object> productPayload);
}
