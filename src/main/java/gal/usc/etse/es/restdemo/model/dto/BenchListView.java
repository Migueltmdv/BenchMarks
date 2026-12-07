package gal.usc.etse.es.restdemo.model.dto;

import java.util.List;

public record BenchListView(Long id, String name, boolean publicList, String ownerId, List<Bench> benches) { }
