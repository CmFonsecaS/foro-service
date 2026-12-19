package cl.duoc.foro.controller;

import static org.hamcrest.Matchers.hasSize;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import cl.duoc.foro.TokensDePrueba;
import cl.duoc.foro.config.SecurityConfig;
import cl.duoc.foro.dto.CategoriaResponse;
import cl.duoc.foro.dto.ComentarioRequest;
import cl.duoc.foro.dto.ComentarioResponse;
import cl.duoc.foro.dto.PublicacionDetalleResponse;
import cl.duoc.foro.dto.PublicacionRequest;
import cl.duoc.foro.dto.PublicacionResponse;
import cl.duoc.foro.exception.AccesoDenegadoException;
import cl.duoc.foro.security.UsuarioActual;
import cl.duoc.foro.service.ForoService;

@WebMvcTest(properties = {
    "app.jwt.secret=" + TokensDePrueba.SECRETO,
    "app.cors.allowed-origins=http://localhost:4200"
})
@Import(SecurityConfig.class)
class ForoControllerTest {

    private static final String TOKEN_ANA = TokensDePrueba.bearer(2L, "ana@foro.test", "USUARIO");
    private static final UsuarioActual ANA = new UsuarioActual(2L, "ana@foro.test", "USUARIO");

    private static final String PUBLICACION_JSON = """
            {"titulo": "Nuevo tema", "contenido": "Contenido del tema", "idCategoria": 1}""";
    private static final PublicacionRequest PUBLICACION =
            new PublicacionRequest("Nuevo tema", "Contenido del tema", 1L);

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private ForoService foroService;

    // ===== Consultas publicas =====

    @Test
    void lasConsultasDelForoNoExigenSesion() throws Exception {
        when(foroService.listarCategorias())
                .thenReturn(List.of(new CategoriaResponse(1L, "Ciencia", "Temas de ciencia")));
        when(foroService.buscarPublicaciones("java", 1L)).thenReturn(List.of(publicacion()));
        when(foroService.verPublicacion(10L))
                .thenReturn(new PublicacionDetalleResponse(publicacion(), List.of(comentario())));

        mvc.perform(get("/api/foro/categorias"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].nombre").value("Ciencia"));
        mvc.perform(get("/api/foro/publicaciones").param("q", "java").param("idCategoria", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(1)));
        mvc.perform(get("/api/foro/publicaciones/10"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.comentarios", hasSize(1)));
    }

    @Test
    void publicarYVerLoPropioExigeSesion() throws Exception {
        mvc.perform(get("/api/foro/mis-publicaciones")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/foro/mis-comentarios")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/foro/publicaciones")
                .contentType(MediaType.APPLICATION_JSON).content(PUBLICACION_JSON))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(foroService);
    }

    // ===== Acciones del usuario del token =====

    @Test
    void elAutorSeObtieneDelToken() throws Exception {
        when(foroService.publicar(PUBLICACION, ANA)).thenReturn(publicacion());

        mvc.perform(post("/api/foro/publicaciones").header("Authorization", TOKEN_ANA)
                .contentType(MediaType.APPLICATION_JSON).content(PUBLICACION_JSON))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.idAutor").value(2));
    }

    @Test
    void listaLoPropio() throws Exception {
        when(foroService.misPublicaciones(ANA)).thenReturn(List.of(publicacion()));
        when(foroService.misComentarios(ANA)).thenReturn(List.of(comentario()));

        mvc.perform(get("/api/foro/mis-publicaciones").header("Authorization", TOKEN_ANA))
                .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(1)));
        mvc.perform(get("/api/foro/mis-comentarios").header("Authorization", TOKEN_ANA))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].contenido").value("Buen tema"));
    }

    @Test
    void editaYEliminaUnaPublicacion() throws Exception {
        when(foroService.editarPublicacion(10L, PUBLICACION, ANA)).thenReturn(publicacion());

        mvc.perform(put("/api/foro/publicaciones/10").header("Authorization", TOKEN_ANA)
                .contentType(MediaType.APPLICATION_JSON).content(PUBLICACION_JSON))
                .andExpect(status().isOk()).andExpect(jsonPath("$.titulo").value("Nuevo tema"));
        mvc.perform(delete("/api/foro/publicaciones/10").header("Authorization", TOKEN_ANA))
                .andExpect(status().isNoContent());
        verify(foroService).eliminarPublicacion(10L, ANA);
    }

    @Test
    void comentaYEliminaUnComentario() throws Exception {
        when(foroService.comentar(10L, new ComentarioRequest("Buen tema"), ANA)).thenReturn(comentario());

        mvc.perform(post("/api/foro/publicaciones/10/comentarios").header("Authorization", TOKEN_ANA)
                .contentType(MediaType.APPLICATION_JSON).content("{\"contenido\": \"Buen tema\"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.contenido").value("Buen tema"));
        mvc.perform(delete("/api/foro/comentarios/5").header("Authorization", TOKEN_ANA))
                .andExpect(status().isNoContent());
        verify(foroService).eliminarComentario(5L, ANA);
    }

    // ===== Validaciones y errores =====

    @Test
    void publicacionInvalidaDevuelve400ConElDetalle() throws Exception {
        mvc.perform(post("/api/foro/publicaciones").header("Authorization", TOKEN_ANA)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"titulo\": \"abc\", \"contenido\": \"Contenido del tema\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.titulo").value("El titulo debe tener entre 5 y 200 caracteres"))
                .andExpect(jsonPath("$.errors.idCategoria").value("La categoria es obligatoria"));
        verifyNoInteractions(foroService);
    }

    @Test
    void formatoInvalidoDevuelve400() throws Exception {
        mvc.perform(get("/api/foro/publicaciones/abc")).andExpect(status().isBadRequest());
    }

    @Test
    void eliminarLoAjenoDevuelve403() throws Exception {
        doThrow(new AccesoDenegadoException("Solo el autor puede eliminar el comentario"))
                .when(foroService).eliminarComentario(6L, ANA);

        mvc.perform(delete("/api/foro/comentarios/6").header("Authorization", TOKEN_ANA))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Solo el autor puede eliminar el comentario"));
    }

    @Test
    void errorInesperadoNoExponeElDetalle() throws Exception {
        when(foroService.listarCategorias()).thenThrow(new IllegalStateException("detalle interno"));

        mvc.perform(get("/api/foro/categorias"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.message").value("Ocurrio un error inesperado"));
    }

    @Test
    void rutaInexistenteDevuelve404() throws Exception {
        mvc.perform(get("/api/no-existe").header("Authorization", TOKEN_ANA))
                .andExpect(status().isNotFound());
    }

    @Test
    void corsPermiteElOrigenDelFrontend() throws Exception {
        mvc.perform(options("/api/foro/publicaciones")
                .header("Origin", "http://localhost:4200")
                .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:4200"));
    }

    private static PublicacionResponse publicacion() {
        return new PublicacionResponse(10L, "Nuevo tema", "Contenido del tema",
                2L, "Ana Garcia", 1L, "Ciencia", "ACTIVO", 0, null);
    }

    private static ComentarioResponse comentario() {
        return new ComentarioResponse(5L, 10L, "Nuevo tema", "Buen tema", 2L, "Ana Garcia", "ACTIVO", null);
    }
}
