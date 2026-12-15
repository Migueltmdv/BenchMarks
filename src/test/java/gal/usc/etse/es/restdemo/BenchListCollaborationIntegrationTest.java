package gal.usc.etse.es.restdemo;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Comprueba las listas compartidas (colaboradores con permisos limitados), la limpieza de
 * colaboraciones al borrar cuentas o listas y la negociación del mapa de una lista
 * ({@code application/geo+json} o KML).
 */
class BenchListCollaborationIntegrationTest extends IntegrationTest {
    private static final String GEO_JSON = "application/geo+json";
    private static final String KML = "application/vnd.google-earth.kml+xml";

    private String ownerId;
    private String owner;
    private String collaboratorId;
    private String collaborator;
    private String stranger;

    @BeforeEach
    void setUp() throws Exception {
        ownerId = newUser();
        owner = login(ownerId, "Contrasinal1");
        collaboratorId = newUser();
        collaborator = login(collaboratorId, "Contrasinal1");
        stranger = login(newUser(), "Contrasinal1");
    }

    private long createList(String token, String name, boolean publicList, Long benchId) throws Exception {
        String body = "{\"name\":\"" + name + "\",\"publicList\":" + publicList + (benchId == null ? "" : ",\"benchId\":" + benchId) + "}";
        return json(mvc.perform(post("/bench-lists").header(HttpHeaders.AUTHORIZATION, token)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn()).get("id").asLong();
    }

    @Test
    void aPropietariaXestionaColaboradoresQueEngadenBancosPeroNonEditanALista() throws Exception {
        long id = createList(owner, "Compartida", false, 3L);
        String list = "/bench-lists/" + id;

        // Una lista privada es invisible (404) para quien no colabora, igual que cualquier lista privada ajena.
        mvc.perform(get(list).header(HttpHeaders.AUTHORIZATION, collaborator)).andExpect(status().isNotFound());

        // Añadir un colaborador es idempotente.
        mvc.perform(put(list + "/members/" + collaboratorId).header(HttpHeaders.AUTHORIZATION, owner)).andExpect(status().isNoContent());
        mvc.perform(put(list + "/members/" + collaboratorId).header(HttpHeaders.AUTHORIZATION, owner)).andExpect(status().isNoContent());
        mvc.perform(get(list + "/members").header(HttpHeaders.AUTHORIZATION, owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].userId").value(collaboratorId))
                .andExpect(jsonPath("$[0].displayName").isString())
                .andExpect(jsonPath("$[0].password").doesNotExist());
        mvc.perform(put(list + "/members/" + ownerId).header(HttpHeaders.AUTHORIZATION, owner)).andExpect(status().isConflict());
        mvc.perform(put(list + "/members/non.existe.nunca").header(HttpHeaders.AUTHORIZATION, owner)).andExpect(status().isNotFound());

        // El colaborador ve la lista privada y puede añadir y quitar bancos.
        mvc.perform(get(list).header(HttpHeaders.AUTHORIZATION, collaborator))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.members[0].userId").value(collaboratorId));
        mvc.perform(put(list + "/benches/6").header(HttpHeaders.AUTHORIZATION, collaborator)).andExpect(status().isNoContent());
        mvc.perform(get(list).header(HttpHeaders.AUTHORIZATION, owner)).andExpect(jsonPath("$.benches.length()").value(2));
        mvc.perform(delete(list + "/benches/3").header(HttpHeaders.AUTHORIZATION, collaborator)).andExpect(status().isNoContent());

        // Pero no puede renombrarla, borrarla ni gestionar colaboradores.
        mvc.perform(patch(list).header(HttpHeaders.AUTHORIZATION, collaborator).contentType(JSON_PATCH)
                        .content("[{\"op\":\"replace\",\"path\":\"/name\",\"value\":\"Miña\"}]"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
        mvc.perform(delete(list).header(HttpHeaders.AUTHORIZATION, collaborator)).andExpect(status().isForbidden());
        mvc.perform(put(list + "/members/" + ownerId).header(HttpHeaders.AUTHORIZATION, collaborator)).andExpect(status().isForbidden());

                mvc.perform(get(list).header(HttpHeaders.AUTHORIZATION, stranger)).andExpect(status().isNotFound());
        mvc.perform(get(list + "/members").header(HttpHeaders.AUTHORIZATION, stranger)).andExpect(status().isNotFound());
        mvc.perform(put(list + "/benches/7").header(HttpHeaders.AUTHORIZATION, stranger)).andExpect(status().isNotFound());

        // En el listado de cada usuario la lista aparece con su rol.
        mvc.perform(get("/bench-lists/page").param("scope", "mine").param("q", "Compartida").header(HttpHeaders.AUTHORIZATION, collaborator))
                .andExpect(jsonPath("$._embedded.lists[0].list.id").value(id))
                .andExpect(jsonPath("$._embedded.lists[0].role").value("COLLABORATOR"));
        mvc.perform(get("/bench-lists/page").param("scope", "mine").param("q", "Compartida").header(HttpHeaders.AUTHORIZATION, owner))
                .andExpect(jsonPath("$._embedded.lists[0].role").value("OWNER"));
        mvc.perform(get("/bench-lists/shared").header(HttpHeaders.AUTHORIZATION, collaborator))
                .andExpect(jsonPath("$[*].id", hasItem((int) id)));

        // El colaborador puede salir de la lista quitándose a sí mismo.
        mvc.perform(delete(list + "/members/" + collaboratorId).header(HttpHeaders.AUTHORIZATION, collaborator)).andExpect(status().isNoContent());
        mvc.perform(get(list).header(HttpHeaders.AUTHORIZATION, collaborator)).andExpect(status().isNotFound());
        mvc.perform(get("/bench-lists/shared").header(HttpHeaders.AUTHORIZATION, collaborator))
                .andExpect(jsonPath("$[*].id", not(hasItem((int) id))));
        // La propietaria no puede salir de su propia lista.
        mvc.perform(delete(list + "/members/" + ownerId).header(HttpHeaders.AUTHORIZATION, owner)).andExpect(status().isConflict());
    }

    @Test
    void borrarContasOuListasLimpaAsColaboracions() throws Exception {
        long id = createList(owner, "Para borrar", true, null);
        mvc.perform(put("/bench-lists/" + id + "/members/" + collaboratorId).header(HttpHeaders.AUTHORIZATION, owner))
                .andExpect(status().isNoContent());

        // Borrar la cuenta colaboradora no choca con la clave foránea y la quita de la lista.
        mvc.perform(delete("/users/" + collaboratorId).header(HttpHeaders.AUTHORIZATION, collaborator)).andExpect(status().isNoContent());
        mvc.perform(get("/bench-lists/" + id + "/members").header(HttpHeaders.AUTHORIZATION, owner))
                .andExpect(jsonPath("$.length()").value(0));

                String otherId = newUser();
        mvc.perform(put("/bench-lists/" + id + "/members/" + otherId).header(HttpHeaders.AUTHORIZATION, owner)).andExpect(status().isNoContent());
        mvc.perform(delete("/bench-lists/" + id).header(HttpHeaders.AUTHORIZATION, owner)).andExpect(status().isNoContent());

        // Tampoco choca borrar la cuenta propietaria de una lista con colaboradores.
        long other = createList(owner, "Outra", false, null);
        mvc.perform(put("/bench-lists/" + other + "/members/" + otherId).header(HttpHeaders.AUTHORIZATION, owner)).andExpect(status().isNoContent());
        mvc.perform(delete("/users/" + ownerId).header(HttpHeaders.AUTHORIZATION, owner)).andExpect(status().isNoContent());
    }

    @Test
    void oMapaDaListaNegociaGeoJsonEKml() throws Exception {
        long benchId = json(mvc.perform(post("/benches").header(HttpHeaders.AUTHORIZATION, owner).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cords\":\"42.88,-8.54\",\"type\":\"Pedra & madeira\",\"photo\":{\"photoID\":" + uploadPhoto(owner) + "}}"))
                .andExpect(status().isCreated()).andReturn()).get("benchID").asLong();
        long id = createList(owner, "Mapa", false, benchId);
        String map = "/bench-lists/" + id + "/map";

        // RFC 7946: las coordenadas de un Point van en orden [longitud, latitud].
        mvc.perform(get(map).header(HttpHeaders.AUTHORIZATION, owner).accept(GEO_JSON))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(GEO_JSON))
                .andExpect(jsonPath("$.type").value("FeatureCollection"))
                .andExpect(jsonPath("$.name").value("Mapa"))
                .andExpect(jsonPath("$.features.length()").value(1))
                .andExpect(jsonPath("$.features[0].type").value("Feature"))
                .andExpect(jsonPath("$.features[0].geometry.type").value("Point"))
                .andExpect(jsonPath("$.features[0].geometry.coordinates[0]").value(-8.54))
                .andExpect(jsonPath("$.features[0].geometry.coordinates[1]").value(42.88))
                .andExpect(jsonPath("$.features[0].properties.benchID").value(benchId))
                .andExpect(jsonPath("$.features[0].properties.type").value("Pedra & madeira"))
                .andExpect(jsonPath("$.features[0].properties.likes").value(0))
                .andExpect(jsonPath("$.features[0].properties.googleMapsUrl")
                        .value("https://www.google.com/maps/search/?api=1&query=42.88,-8.54"));

        // Sin un Accept concreto se sirve GeoJSON.
        mvc.perform(get(map).header(HttpHeaders.AUTHORIZATION, owner))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(GEO_JSON));

        // KML se pide por Accept o con ?format=kml y se sirve como adjunto descargable.
        mvc.perform(get(map).header(HttpHeaders.AUTHORIZATION, owner).accept(KML))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(KML))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, containsString("attachment")))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, containsString(".kml")))
                .andExpect(content().string(containsString("<kml xmlns=\"http://www.opengis.net/kml/2.2\">")))
                .andExpect(content().string(containsString("<coordinates>-8.54,42.88,0</coordinates>")))
                .andExpect(content().string(containsString("Pedra &amp; madeira")));
        mvc.perform(get(map).param("format", "kml").header(HttpHeaders.AUTHORIZATION, owner))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(KML));

                mvc.perform(get(map).header(HttpHeaders.AUTHORIZATION, owner).accept("text/csv"))
                .andExpect(status().isNotAcceptable())
                .andExpect(jsonPath("$.status").value(406));
        mvc.perform(get(map).param("format", "csv").header(HttpHeaders.AUTHORIZATION, owner))
                .andExpect(status().isBadRequest());

        // El mapa tiene la misma visibilidad que la lista.
        mvc.perform(get(map).header(HttpHeaders.AUTHORIZATION, stranger).accept(GEO_JSON)).andExpect(status().isNotFound());
        mvc.perform(put("/bench-lists/" + id + "/members/" + collaboratorId).header(HttpHeaders.AUTHORIZATION, owner));
        mvc.perform(get(map).header(HttpHeaders.AUTHORIZATION, collaborator).accept(KML)).andExpect(status().isOk());
    }

    @Test
    void osDatosDeExemploTeñenListasCompartidas() throws Exception {
        mvc.perform(get("/bench-lists/shared").header(HttpHeaders.AUTHORIZATION, login("xoel.varela", "1234")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.name == 'Ideas para o domingo')].ownerId").value(hasItem("alba.souto")));
    }

    @Test
    void aConfiguracionDoClienteEPublica() throws Exception {
        mvc.perform(get("/client-config"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("googleMapsApiKey")))
                .andExpect(jsonPath("$.googleMapsApiKey").value(nullValue()));
    }
}
