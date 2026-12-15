package gal.usc.etse.es.restdemo.repository;

import gal.usc.etse.es.restdemo.model.dto.BenchFilter;
import gal.usc.etse.es.restdemo.model.entity.Bench;
import gal.usc.etse.es.restdemo.model.entity.BenchLike;
import gal.usc.etse.es.restdemo.model.entity.Valoracion;
import jakarta.persistence.criteria.Nulls;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Order;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Filtros dinámicos del listado de bancos con la API Criteria (Specifications). Cada filtro es una
 * Specification independiente y {@link #matching} combina con AND solo los que llegan en la petición:
 * así {@code type}, {@code q}, {@code near} y {@code likedBy} se pueden usar juntos sin escribir un
 * método de repositorio por cada combinación.
 */
public final class BenchSpecifications {
    // Kilómetros por grado de latitud y por grado de longitud en el ecuador.
    private static final double KM_PER_DEGREE_LAT = 110.574;
    private static final double KM_PER_DEGREE_LON = 111.320;

    private BenchSpecifications() { }

    public static Specification<Bench> matching(BenchFilter filter) {
        List<Specification<Bench>> specs = new ArrayList<>();
        if (filter.type() != null) specs.add(typeContains(filter.type()));
        if (filter.q() != null) specs.add(typeOrCordsContain(filter.q()));
        if (filter.near() != null) specs.add(near(filter.near(), filter.radiusKm()));
        if (filter.likedBy() != null) specs.add(likedBy(filter.likedBy()));
        return Specification.allOf(specs);
    }

    public static Specification<Bench> typeContains(String type) {
        return (root, query, cb) -> contains(cb, root.get("type"), type);
    }

    public static Specification<Bench> typeOrCordsContain(String text) {
        return (root, query, cb) -> cb.or(contains(cb, root.get("type"), text), contains(cb, root.get("cords"), text));
    }

    /** Bancos con un «me gusta» del usuario (EXISTS sobre bench_likes). Al filtrar en la consulta, la paginación y el total son correctos. */
    public static Specification<Bench> likedBy(String userId) {
        return (root, query, cb) -> {
            Subquery<Integer> vote = query.subquery(Integer.class);
            Root<BenchLike> like = vote.from(BenchLike.class);
            vote.select(cb.literal(1)).where(
                    cb.equal(like.get("bench"), root),
                    cb.equal(like.get("user").get("userID"), userId));
            return cb.exists(vote);
        };
    }

    /**
     * Bancos a menos de {@code radiusKm} del punto. Usa una distancia aproximada (proyección
     * equirrectangular: x = Δlon·cos(lat0), y = Δlat, y se compara x² + y² ≤ r²), suficiente para
     * radios de pocos kilómetros. Como {@code cords} se guarda como texto "lat,lon", se separa en la
     * propia consulta con locate y substring.
     */
    public static Specification<Bench> near(BenchFilter.Point point, double radiusKm) {
        return (root, query, cb) -> {
            Expression<String> cords = root.get("cords");
            Expression<Integer> comma = cb.locate(cords, ",");
            Expression<Double> lat = cb.substring(cords, cb.literal(1), cb.diff(comma, 1)).cast(Double.class);
            Expression<Double> lon = cb.substring(cords, cb.sum(comma, 1)).cast(Double.class);
            double lonScale = KM_PER_DEGREE_LON * Math.cos(Math.toRadians(point.lat()));
            Expression<Double> x = cb.prod(cb.diff(lon, point.lon()), lonScale);
            Expression<Double> y = cb.prod(cb.diff(lat, point.lat()), KM_PER_DEGREE_LAT);
            return cb.le(cb.sum(cb.prod(x, x), cb.prod(y, y)), radiusKm * radiusKm);
        };
    }

    /**
     * Ordenación dentro de la Specification para admitir {@code reviews} (número de valoraciones,
     * con una subconsulta) junto a los campos normales. No se aplica a la consulta de recuento de la
     * página, que no necesita ORDER BY.
     */
    public static Specification<Bench> orderedBy(Sort sort) {
        return (root, query, cb) -> {
            if (query.getResultType() != Long.class && query.getResultType() != long.class) {
                List<Order> orders = new ArrayList<>();
                for (Sort.Order order : sort) {
                    Expression<?> key = "reviews".equals(order.getProperty())
                            ? reviewCount(root, query.subquery(Long.class), cb)
                            : root.get(order.getProperty());
                    // Los bancos sin valoraciones (averageMark null) van al final en ambos sentidos.
                    orders.add(order.isAscending() ? cb.asc(key, Nulls.LAST) : cb.desc(key, Nulls.LAST));
                }
                query.orderBy(orders);
            }
            return cb.conjunction();
        };
    }

    private static Subquery<Long> reviewCount(Root<Bench> bench, Subquery<Long> count, CriteriaBuilder cb) {
        Root<Valoracion> review = count.from(Valoracion.class);
        return count.select(cb.count(review)).where(cb.equal(review.get("benchOfReview"), bench));
    }

    // LIKE '%texto%' sin distinguir mayúsculas; los comodines que escribe el usuario se escapan.
    private static jakarta.persistence.criteria.Predicate contains(CriteriaBuilder cb, Expression<String> field, String text) {
        String escaped = text.toLowerCase(Locale.ROOT).replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
        return cb.like(cb.lower(field), "%" + escaped + "%", '\\');
    }
}
