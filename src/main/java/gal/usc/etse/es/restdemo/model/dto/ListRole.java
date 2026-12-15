package gal.usc.etse.es.restdemo.model.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/** Relación de la cuenta activa con una lista; una lista guardada o ajena no tiene rol (null). */
@Schema(description = "Relación da conta activa coa lista: OWNER (propietaria) ou COLLABORATOR")
public enum ListRole { OWNER, COLLABORATOR }
