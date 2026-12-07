package gal.usc.etse.es.restdemo.model.dto;

import org.jspecify.annotations.Nullable;

import java.util.List;

public record BenchCursorPage(List<Bench> data, @Nullable Long nextCursor) { }
