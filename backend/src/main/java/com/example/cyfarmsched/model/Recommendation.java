package com.example.cyfarmsched.model;

import java.util.List;

/** 时间窗推荐结果：给定任务时间窗，可用的农机与驾驶员。 */
public record Recommendation(
        List<Machine> machines,
        List<Driver> drivers) {
}
