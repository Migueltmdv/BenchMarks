package gal.usc.etse.es.restdemo;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import java.util.Base64;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Comprueba que solo el propietario (o un administrador) modifica o borra bancos, valoraciones
 * y fotos, la validación de las fotos subidas y que el like es idempotente.
 */
class OwnershipIntegrationTest extends IntegrationTest {
    private String owner;
    private String other;
    private String admin;

    @BeforeEach
    void setUp() throws Exception {
        owner = login(newUser(), "Contrasinal1");
        other = login(newUser(), "Contrasinal1");
        admin = login("admin", "1234");
    }

    private long createBench(String token, String cords, String type, long photoId) throws Exception {
        String body = """
                {"cords":"%s","type":"%s","photo":{"photoID":%d}}
                """.formatted(cords, type, photoId);
        var result = mvc.perform(post("/benches").header(HttpHeaders.AUTHORIZATION, token)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andReturn();
        return json(result).get("benchID").asLong();
    }

    @Test
    void soOPropietarioOuUnAdminEditanEBorranUnBanco() throws Exception {
        long id = createBench(owner, " 42.88 , -8.54 ", "Pedra", uploadPhoto(owner));
        mvc.perform(get("/benches/" + id).header(HttpHeaders.AUTHORIZATION, other))
                .andExpect(jsonPath("$.cords").value("42.88,-8.54"))
                .andExpect(jsonPath("$.owner").isString());

        String patchBody = "[{\"op\":\"replace\",\"path\":\"/type\",\"value\":\"Madeira\"}]";
        mvc.perform(patch("/benches/" + id).header(HttpHeaders.AUTHORIZATION, other).contentType(JSON_PATCH).content(patchBody))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
        mvc.perform(delete("/benches/" + id).header(HttpHeaders.AUTHORIZATION, other))
                .andExpect(status().isForbidden());

        mvc.perform(patch("/benches/" + id).header(HttpHeaders.AUTHORIZATION, owner).contentType(JSON_PATCH).content(patchBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.type").value("Madeira"));
        mvc.perform(patch("/benches/" + id).header(HttpHeaders.AUTHORIZATION, owner).contentType(JSON_PATCH)
                        .content("[{\"op\":\"replace\",\"path\":\"/type\",\"value\":\"\"}]"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.type").exists());
        mvc.perform(patch("/benches/" + id).header(HttpHeaders.AUTHORIZATION, admin).contentType(JSON_PATCH).content(patchBody))
                .andExpect(status().isOk());

        mvc.perform(delete("/benches/" + id).header(HttpHeaders.AUTHORIZATION, owner)).andExpect(status().isNoContent());
        mvc.perform(get("/benches/" + id).header(HttpHeaders.AUTHORIZATION, owner)).andExpect(status().isNotFound());
    }

    @Test
    void oAutorPodeBorrarASuaValoracionPeroOutroUsuarioNon() throws Exception {
        var created = mvc.perform(post("/valoraciones").header(HttpHeaders.AUTHORIZATION, owner)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"benchOfReview\":{\"benchID\":3},\"mark\":8}"))
                .andExpect(status().isCreated()).andReturn();
        long id = json(created).get("reviewId").asLong();

        mvc.perform(delete("/valoraciones/" + id).header(HttpHeaders.AUTHORIZATION, other)).andExpect(status().isForbidden());
        mvc.perform(patch("/valoraciones/" + id).header(HttpHeaders.AUTHORIZATION, other).contentType(JSON_PATCH)
                        .content("[{\"op\":\"replace\",\"path\":\"/mark\",\"value\":1}]"))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/valoraciones/" + id).header(HttpHeaders.AUTHORIZATION, owner)).andExpect(status().isNoContent());
        mvc.perform(delete("/valoraciones/" + id).header(HttpHeaders.AUTHORIZATION, owner)).andExpect(status().isNotFound());
    }

    @Test
    void fotosSoJpegOuPngRealesDeAta2Mb() throws Exception {
        String fake = Base64.getEncoder().encodeToString("<html><script>alert(1)</script></html>".getBytes());
        mvc.perform(post("/photos").header(HttpHeaders.AUTHORIZATION, owner).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"contentType\":\"image/png\",\"data\":\"" + fake + "\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.type").value("/error/unprocessable-content"))
                .andExpect(jsonPath("$.detail").value("Só se admiten fotos JPEG ou PNG"));

        byte[] big = new byte[2 * 1024 * 1024 + 1];
        big[0] = (byte) 0xFF; big[1] = (byte) 0xD8; big[2] = (byte) 0xFF;
        mvc.perform(post("/photos").header(HttpHeaders.AUTHORIZATION, owner).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"data\":\"" + Base64.getEncoder().encodeToString(big) + "\"}"))
                .andExpect(status().isContentTooLarge());

        mvc.perform(post("/photos").header(HttpHeaders.AUTHORIZATION, owner).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.data").exists());
        mvc.perform(post("/photos").header(HttpHeaders.AUTHORIZATION, owner).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"data\":\"isto non é base64!\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void soQuenSubiuAFotoPodeBorralaENonSeBorraSeEstaEnUso() throws Exception {
        var uploaded = mvc.perform(post("/photos").header(HttpHeaders.AUTHORIZATION, owner).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"resolution\":\"9999x9999\",\"size\":1,\"data\":\"data:image/png;base64," + PNG_1X1 + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.resolution").value("1x1"))
                .andExpect(jsonPath("$.size").value(69))
                .andReturn();
        long photoId = json(uploaded).get("photoID").asLong();

        // La imagen es pública como el resto del catálogo, pero borrarla exige token.
        mvc.perform(get("/photos/" + photoId + "/image"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_PNG));
        mvc.perform(delete("/photos/" + photoId)).andExpect(status().isUnauthorized());
        mvc.perform(get("/photos/" + photoId + "/image").header(HttpHeaders.AUTHORIZATION, owner))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_PNG));

        // Otro usuario no puede usarla en su banco ni borrarla.
        mvc.perform(post("/benches").header(HttpHeaders.AUTHORIZATION, other).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cords\":\"42,-8\",\"type\":\"Pedra\",\"photo\":{\"photoID\":" + photoId + "}}"))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/photos/" + photoId).header(HttpHeaders.AUTHORIZATION, other)).andExpect(status().isForbidden());

        // En uso por un banco: 409, incluso para su autor.
        long benchId = createBench(owner, "42,-8", "Pedra", photoId);
        mvc.perform(delete("/photos/" + photoId).header(HttpHeaders.AUTHORIZATION, owner))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));

        mvc.perform(delete("/benches/" + benchId).header(HttpHeaders.AUTHORIZATION, owner)).andExpect(status().isNoContent());
        // Borrar el banco no borra la foto (es un recurso independiente); ya libre, se puede borrar.
        mvc.perform(get("/photos/" + photoId).header(HttpHeaders.AUTHORIZATION, owner)).andExpect(status().isOk());
        mvc.perform(delete("/photos/" + photoId).header(HttpHeaders.AUTHORIZATION, owner)).andExpect(status().isNoContent());

        var second = mvc.perform(post("/photos").header(HttpHeaders.AUTHORIZATION, owner).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"data\":\"" + PNG_1X1 + "\"}"))
                .andExpect(status().isCreated()).andReturn();
        mvc.perform(delete("/photos/" + json(second).get("photoID").asLong()).header(HttpHeaders.AUTHORIZATION, owner))
                .andExpect(status().isNoContent());
    }

    @Test
    void likeEUnlikeSonIdempotentes() throws Exception {
        long id = createBench(owner, "43.36,-8.41", "Metal", uploadPhoto(owner));
        mvc.perform(put("/benches/" + id + "/like").header(HttpHeaders.AUTHORIZATION, other))
                .andExpect(status().isOk()).andExpect(jsonPath("$.likes").value(1));
        mvc.perform(put("/benches/" + id + "/like").header(HttpHeaders.AUTHORIZATION, other))
                .andExpect(status().isOk()).andExpect(jsonPath("$.likes").value(1));
        mvc.perform(put("/benches/" + id + "/like").header(HttpHeaders.AUTHORIZATION, owner))
                .andExpect(status().isOk()).andExpect(jsonPath("$.likes").value(2));
        // El like es idempotente, así que solo se admite con PUT.
        mvc.perform(post("/benches/" + id + "/like").header(HttpHeaders.AUTHORIZATION, owner))
                .andExpect(status().isMethodNotAllowed());
        mvc.perform(delete("/benches/" + id + "/like").header(HttpHeaders.AUTHORIZATION, other))
                .andExpect(status().isOk()).andExpect(jsonPath("$.likes").value(1));
        mvc.perform(delete("/benches/" + id + "/like").header(HttpHeaders.AUTHORIZATION, other))
                .andExpect(status().isOk()).andExpect(jsonPath("$.likes").value(1));
        mvc.perform(get("/benches/liked").header(HttpHeaders.AUTHORIZATION, other))
                .andExpect(jsonPath("$[?(@ == " + id + ")]").isEmpty());
        mvc.perform(put("/benches/999999/like").header(HttpHeaders.AUTHORIZATION, other)).andExpect(status().isNotFound());
    }
}
