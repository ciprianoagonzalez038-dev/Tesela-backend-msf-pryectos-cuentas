package com.springboot.cloud.cagr.xrello.cuentas.security.identidad;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;

import com.springboot.cloud.cagr.xrello.cuentas.domain.Usuario;
import com.springboot.cloud.cagr.xrello.cuentas.repository.UsuarioRepository;
import com.springboot.cloud.cagr.xrello.cuentas.repository.UsuarioRolSistemaRepository;

@DisplayName("RolesSistema — roles de sistema de Proyectos: tabla local + directorio (aditivo, con cache)")
class RolesSistemaTest {

    private static final Long LOCAL = 7L;
    private static final Long DIRECTORIO = 2901L;

    private UsuarioRolSistemaRepository locales;
    private UsuarioRepository usuarios;
    private UsuarioDirectorioPort directorio;

    @BeforeEach
    void preparar() {
        locales = mock(UsuarioRolSistemaRepository.class);
        usuarios = mock(UsuarioRepository.class);
        directorio = mock(UsuarioDirectorioPort.class);
        when(locales.findCodigosRolByUsuarioId(LOCAL)).thenReturn(List.of());
        Usuario u = new Usuario();
        u.setSubjectExterno(String.valueOf(DIRECTORIO));
        when(usuarios.findById(LOCAL)).thenReturn(Optional.of(u));
    }

    private RolesSistema roles(boolean desdeDirectorio) {
        return new RolesSistema(locales, usuarios, directorio, desdeDirectorio);
    }

    private static List<String> codigos(List<GrantedAuthority> a) {
        return a.stream().map(GrantedAuthority::getAuthority).sorted().toList();
    }

    @Test
    @DisplayName("sin roles en ninguna fuente: ninguna autoridad (el caso de casi todas las personas)")
    void sinRoles() {
        when(directorio.rolesEnAplicacion(DIRECTORIO, "XRELLO")).thenReturn(List.of());

        assertThat(roles(true).autoridadesDe(LOCAL)).isEmpty();
    }

    @Test
    @DisplayName("lo que ya tenia en la tabla local sigue valiendo (nada cambia para quien ya funcionaba)")
    void soloLocal() {
        when(locales.findCodigosRolByUsuarioId(LOCAL)).thenReturn(List.of("SOPORTE"));

        assertThat(codigos(roles(true).autoridadesDe(LOCAL))).containsExactly("ROLE_SOPORTE");
    }

    @Test
    @DisplayName("un rol asignado en el directorio tambien cuenta, y se UNE con los locales sin duplicar")
    void union() {
        when(locales.findCodigosRolByUsuarioId(LOCAL)).thenReturn(List.of("SOPORTE"));
        when(directorio.rolesEnAplicacion(DIRECTORIO, "XRELLO")).thenReturn(List.of("SOPORTE", "AUDITOR"));

        assertThat(codigos(roles(true).autoridadesDe(LOCAL))).containsExactly("ROLE_AUDITOR", "ROLE_SOPORTE");
    }

    @Test
    @DisplayName("del directorio solo se aceptan SOPORTE y AUDITOR: otro codigo del catalogo de XRELLO no se vuelve autoridad")
    void listaBlanca() {
        when(directorio.rolesEnAplicacion(DIRECTORIO, "XRELLO")).thenReturn(List.of("ADMIN", "SOPORTE", "OWNER"));

        assertThat(codigos(roles(true).autoridadesDe(LOCAL))).containsExactly("ROLE_SOPORTE");
    }

    @Test
    @DisplayName("el resultado del directorio se guarda: varias peticiones seguidas hacen UNA sola llamada a ms-usuario")
    void cache() {
        when(directorio.rolesEnAplicacion(DIRECTORIO, "XRELLO")).thenReturn(List.of("AUDITOR"));
        RolesSistema r = roles(true);

        for (int i = 0; i < 5; i++) {
            assertThat(codigos(r.autoridadesDe(LOCAL))).containsExactly("ROLE_AUDITOR");
        }

        verify(directorio, times(1)).rolesEnAplicacion(DIRECTORIO, "XRELLO");
    }

    @Test
    @DisplayName("si ms-usuario no responde: se queda solo con la tabla local (nunca suma roles sin confirmar), no propaga el error y NO cachea el fallo")
    void directorioCaido() {
        when(locales.findCodigosRolByUsuarioId(LOCAL)).thenReturn(List.of("AUDITOR"));
        when(directorio.rolesEnAplicacion(DIRECTORIO, "XRELLO")).thenThrow(new IllegalStateException("ms-usuario caido"));
        RolesSistema r = roles(true);

        assertThat(codigos(r.autoridadesDe(LOCAL))).containsExactly("ROLE_AUDITOR");

        // se recupera apenas vuelve: el fallo no quedo guardado
        org.mockito.Mockito.doReturn(List.of("SOPORTE")).when(directorio).rolesEnAplicacion(DIRECTORIO, "XRELLO");
        assertThat(codigos(r.autoridadesDe(LOCAL))).containsExactly("ROLE_AUDITOR", "ROLE_SOPORTE");
    }

    @Test
    @DisplayName("una cuenta sin identidad del directorio (sin subject numerico) no consulta nada")
    void sinIdentidadDelDirectorio() {
        for (String subject : new String[] { null, "", "  ", "google|abc", "12x" }) {
            Usuario u = new Usuario();
            u.setSubjectExterno(subject);
            when(usuarios.findById(LOCAL)).thenReturn(Optional.of(u));

            assertThat(roles(true).autoridadesDe(LOCAL)).isEmpty();
        }
        verify(directorio, never()).rolesEnAplicacion(org.mockito.ArgumentMatchers.anyLong(), org.mockito.ArgumentMatchers.anyString());
    }

    @Test
    @DisplayName("con app.roles-sistema.desde-directorio=false: solo la tabla local, sin llamadas a ms-usuario (interruptor de seguridad)")
    void interruptorApagado() {
        when(locales.findCodigosRolByUsuarioId(LOCAL)).thenReturn(List.of("SOPORTE"));

        assertThat(codigos(roles(false).autoridadesDe(LOCAL))).containsExactly("ROLE_SOPORTE");
        verify(directorio, never()).rolesEnAplicacion(org.mockito.ArgumentMatchers.anyLong(), org.mockito.ArgumentMatchers.anyString());
    }
}
