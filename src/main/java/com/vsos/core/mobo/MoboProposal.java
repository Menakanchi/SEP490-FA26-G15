package com.vsos.core.mobo;

import java.util.List;
import java.util.Map;

/** Đề xuất tiếp theo của MOBO (sinh từ Python BoTorch); {@code acquisitionValue} null ở giai đoạn khởi tạo. */
public record MoboProposal(Map<String, Double> params, String samplingSource, Double acquisitionValue, List<Integer> paretoTrialNumbers) {

    public static final String INITIAL_DESIGN = "INITIAL_DESIGN";
    public static final String ACQUISITION = "ACQUISITION";
}
