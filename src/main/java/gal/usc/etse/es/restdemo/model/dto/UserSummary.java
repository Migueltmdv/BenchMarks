package gal.usc.etse.es.restdemo.model.dto;

public record UserSummary(String userID, String name, String lastName, String nickname, String location,
                          String description, boolean hasAvatar) { }
