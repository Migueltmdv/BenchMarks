package gal.usc.etse.es.restdemo.controller;

import gal.usc.etse.es.restdemo.exception.InvalidSortException;
import org.springframework.data.domain.Sort;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Traduce el parámetro 'sort' de los listados ("campo" ascendente, "-campo"
 * descendente, "+campo" ascendente) a un Sort de Spring Data.
 * - Cada endpoint declara los campos por los que se puede ordenar: cualquier
 *   otro (p. ej. "owner.password") se rechaza con 400 antes de llegar a la BD.
 * - Si no se pide orden se usa el orden por defecto del listado.
 * - Siempre se añade el identificador como desempate, para que la paginación
 *   sea estable (dos filas con el mismo valor no cambian de página entre peticiones).
 */
public final class SortParameters {
    private SortParameters() { }

    public static Sort parse(List<String> keys, Set<String> allowed, Sort defaultSort, String idProperty) {
        List<Sort.Order> orders = new ArrayList<>();
        for (String raw : keys) {
            for (String key : raw.split(",")) {
                String value = key.strip();
                if (value.isEmpty()) continue;
                boolean descending = value.startsWith("-");
                String property = descending || value.startsWith("+") ? value.substring(1).strip() : value;
                if (!allowed.contains(property)) {
                    throw new InvalidSortException(property, allowed);
                }
                orders.add(descending ? Sort.Order.desc(property) : Sort.Order.asc(property));
            }
        }
        Sort sort = orders.isEmpty() ? defaultSort : Sort.by(orders);
        return sort.getOrderFor(idProperty) == null ? sort.and(Sort.by(Sort.Order.asc(idProperty))) : sort;
    }
}
