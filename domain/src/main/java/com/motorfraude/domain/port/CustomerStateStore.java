package com.motorfraude.domain.port;

import com.motorfraude.domain.model.CustomerState;
import com.motorfraude.domain.model.Transaction;

public interface CustomerStateStore {

    CustomerState recordAndLoad(Transaction transaction);
}
