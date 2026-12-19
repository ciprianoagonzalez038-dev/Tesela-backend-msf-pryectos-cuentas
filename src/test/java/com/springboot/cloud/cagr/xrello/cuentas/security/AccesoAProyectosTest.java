package com.springboot.cloud.cagr.xrello.cuentas.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;

import com.springboot.cloud.cagr.xrello.cuentas.domain.Usuario;
import com.springboot.cloud.cagr.xrello.cuentas.exception.CredencialesInvalidasException;
import com.springboot.cloud.cagr.xrello.cuentas.exception.SinPermisoException;
import com.springboot.cloud.cagr.xrello.cuentas.repository.UsuarioRepository;
import com.springboot.cloud.cagr.xrello.cuentas.security.identidad.AprovisionamientoUsuarioService;
import com.springboot.cloud.cagr.xrello.cuentas.security.identidad.IdentidadRechazadaException;
import com.springboot.cloud.cagr.xrello.cuentas.security.identidad.IdentidadUsuario;
import com.springboot.cloud.cagr.xrello.cuentas.security.identidad.ResolutorIdentidad;
import com.springboot.cloud.cagr.xrello.cuentas.security.identidad.RolesSistema;
import com.springboot.cloud.cagr.xrello.cuentas.security.identidad.UsuarioDirectorioPort;
import com.springboot.cloud.cagr.xrello.cuentas.security.identidad.UsuarioRemoto;

/**
 * El directorio de usuarios es COMPARTIDO con Clubes: una clave válida no basta para entrar a Proyectos. Aquí se prueban las
 * tres puertas por las que Proyectos crea una sesión o una cuenta (login, verificación/restablecimiento y token externo).
 */
@DisplayName("Acceso a Proyectos: una cuenta de otra aplicación no entra")
class AccesoAProyectosTest {

    private UsuarioRepository usuarios;
    private UsuarioDirectorioPort directorio;
    private AprovisionamientoUsuarioService aprovisionamiento;
    private TokenService tokens;
    private RefreshTokenService refresh;
    private AuthService auth;

    private static UsuarioRemoto cuenta(List<String> aplicaciones) {
        return new UsuarioRemoto(7L, "a@b.co", "Ana", null, "a@b.co", aplicaciones);
    }

    @BeforeEach
    void preparar() {
        usuarios = mock(UsuarioRepository.class);
        directorio = mock(UsuarioDirectorioPort.class);
        aprovisionamiento = mock(AprovisionamientoUsuarioService.class);
        tokens = mock(TokenService.class);
        refresh = mock(RefreshTokenService.class);
        auth = new AuthService(usuarios, directorio, aprovisionamiento, tokens, refresh);
    }

    private void permitirSesion() {
        Usuario local = new Usuario();
        when(aprovisionamiento.resolverOAprovisionar(anyString(), anyString(), any(), anyBoolean()))
                .thenReturn(new IdentidadUsuario(1L, "a@b.co", "Ana", false));
        when(usuarios.findById(1L)).thenReturn(Optional.of(local));
        when(tokens.generarAccessToken(local)).thenReturn("access");
        when(refresh.generarYAlmacenar(local)).thenReturn("refresh");
    }

    // ── Puerta 1: login ───────────────────────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("login: la cuenta de Proyectos entra")
    void loginConAcceso() {
        when(directorio.autenticar("a@b.co", "clave")).thenReturn(Optional.of(cuenta(List.of("XRELLO"))));
        permitirSesion();

        assertThat(auth.login("A@B.co", "clave").accessToken()).isEqualTo("access");
    }

    @Test
    @DisplayName("login: una cuenta de Clubes (clave CORRECTA, sin XRELLO) recibe el mismo mensaje que una clave mala y no se le crea cuenta")
    void loginSinAcceso() {
        when(directorio.autenticar("clubes@b.co", "clave")).thenReturn(Optional.of(cuenta(List.of("CLUBES"))));
        when(directorio.autenticar("nadie@b.co", "mala")).thenReturn(Optional.empty());

        Throwable sinAcceso = org.assertj.core.api.Assertions.catchThrowable(() -> auth.login("clubes@b.co", "clave"));
        Throwable claveMala = org.assertj.core.api.Assertions.catchThrowable(() -> auth.login("nadie@b.co", "mala"));

        assertThat(sinAcceso).isInstanceOf(CredencialesInvalidasException.class);
        assertThat(sinAcceso.getMessage()).isEqualTo(claveMala.getMessage());
        verifyNoInteractions(aprovisionamiento, tokens, refresh);
    }

    @Test
    @DisplayName("login: si ms-usuario no informa aplicaciones (versión anterior), se falla CERRADO")
    void loginSinCampo() {
        when(directorio.autenticar("a@b.co", "clave")).thenReturn(Optional.of(cuenta(null)));

        assertThatThrownBy(() -> auth.login("a@b.co", "clave")).isInstanceOf(CredencialesInvalidasException.class);
        verifyNoInteractions(aprovisionamiento);
    }

    // ── Puerta 2: verificación de correo y restablecimiento de clave (inician sesión al terminar) ──────────────

    @Test
    @DisplayName("verificar correo y restablecer clave NO inician sesión en una cuenta que no es de Proyectos")
    void flujosDeCorreo() {
        when(directorio.verificarCorreo("t", "Nueva123!")).thenReturn(cuenta(List.of("CLUBES")));
        when(directorio.confirmarReseteoClave("t", "Nueva123!")).thenReturn(cuenta(List.of("CLUBES")));

        assertThatThrownBy(() -> auth.verificarCorreo("t", "Nueva123!")).isInstanceOf(SinPermisoException.class);
        assertThatThrownBy(() -> auth.confirmarReseteoClave("t", "Nueva123!")).isInstanceOf(SinPermisoException.class);
        verifyNoInteractions(aprovisionamiento, tokens, refresh);
    }

    @Test
    @DisplayName("verificar correo y restablecer clave siguen funcionando para una cuenta de Proyectos")
    void flujosDeCorreoConAcceso() {
        when(directorio.verificarCorreo("t", "Nueva123!")).thenReturn(cuenta(List.of("XRELLO")));
        permitirSesion();

        assertThat(auth.verificarCorreo("t", "Nueva123!").accessToken()).isEqualTo("access");
    }

    // ── Puerta 3: token externo (ms3-oauth) con aprovisionamiento al vuelo ────────────────────────────────────

    private static Jwt jwt(String sub) {
        return Jwt.withTokenValue("t").header("alg", "RS256").subject(sub).claim("email", "a@b.co")
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60)).build();
    }

    private ResolutorIdentidad resolutor() {
        return new ResolutorIdentidad(usuarios, aprovisionamiento, mock(RolesSistema.class), directorio);
    }

    @Test
    @DisplayName("token externo de una cuenta NUEVA sin acceso a Proyectos: 403 y no se crea la cuenta local")
    void tokenExternoSinAcceso() {
        when(usuarios.findBySubjectExterno("2891")).thenReturn(Optional.empty());
        when(directorio.perfil(2891L)).thenReturn(Optional.of(cuenta(List.of("CLUBES"))));

        assertThatThrownBy(() -> resolutor().autenticarTokenExterno(jwt("2891")))
                .isInstanceOfSatisfying(IdentidadRechazadaException.class,
                        e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.FORBIDDEN));
        verify(aprovisionamiento, never()).resolverOAprovisionar(anyString(), any(), any(), anyBoolean());
    }

    @Test
    @DisplayName("token externo de una cuenta que ya no existe en el directorio: 403")
    void tokenExternoSinPerfil() {
        when(usuarios.findBySubjectExterno("2891")).thenReturn(Optional.empty());
        when(directorio.perfil(2891L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> resolutor().autenticarTokenExterno(jwt("2891"))).isInstanceOf(IdentidadRechazadaException.class);
    }

    @Test
    @DisplayName("quien YA tiene cuenta local no genera una consulta a ms-usuario en cada petición")
    void cuentaExistenteNoConsulta() {
        when(usuarios.findBySubjectExterno("2891")).thenReturn(Optional.of(new Usuario()));
        when(aprovisionamiento.resolverOAprovisionar(anyString(), any(), any(), anyBoolean()))
                .thenReturn(new IdentidadUsuario(1L, "a@b.co", "Ana", false));

        resolutor().autenticarTokenExterno(jwt("2891"));

        verifyNoInteractions(directorio);
    }

    @Test
    @DisplayName("una cuenta NUEVA con acceso a Proyectos se aprovisiona normalmente")
    void tokenExternoConAcceso() {
        when(usuarios.findBySubjectExterno("2891")).thenReturn(Optional.empty());
        when(directorio.perfil(2891L)).thenReturn(Optional.of(cuenta(List.of("XRELLO", "CLUBES"))));
        when(aprovisionamiento.resolverOAprovisionar(anyString(), any(), any(), anyBoolean()))
                .thenReturn(new IdentidadUsuario(1L, "a@b.co", "Ana", true));

        resolutor().autenticarTokenExterno(jwt("2891"));

        verify(aprovisionamiento).resolverOAprovisionar(anyString(), any(), any(), anyBoolean());
    }

    @Test
    @DisplayName("un subject que no es un id del directorio (otro emisor) mantiene el comportamiento anterior")
    void subjectNoNumerico() {
        when(usuarios.findBySubjectExterno("google|123")).thenReturn(Optional.empty());
        when(aprovisionamiento.resolverOAprovisionar(anyString(), any(), any(), anyBoolean()))
                .thenReturn(new IdentidadUsuario(1L, "a@b.co", "Ana", true));

        resolutor().autenticarTokenExterno(jwt("google|123"));

        verifyNoInteractions(directorio);
    }
}
