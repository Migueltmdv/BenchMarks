package gal.usc.etse.es.restdemo.model.dto;

import java.time.LocalDate;
import java.util.List;

public record UserProfile(UserSummary user, List<Review> reviews, List<BenchListView> lists, List<Bench> likes) {
    public record Review(Bench bench, LocalDate date, Integer mark, String note) { }
}
