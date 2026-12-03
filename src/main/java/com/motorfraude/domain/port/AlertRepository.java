package com.motorfraude.domain.port;

import com.motorfraude.domain.model.Alert;

public interface AlertRepository {

    boolean saveWithOutbox(Alert alert);
}
