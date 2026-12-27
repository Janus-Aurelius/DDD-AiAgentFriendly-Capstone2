package com.retail.pim.syndication.domain;

import com.retail.pim.catalog.domain.repository.ProductRepository;
import org.springframework.transaction.annotation.Transactional;

@Transactional
public class ForbiddenArchitectureFixture {
    private ProductRepository foreignRepository;
}
