package com.springboot.cloud.cagr.xrello.cuentas.security.identidad;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Identidad devuelta por ms-usuario (autenticar o crear). Proyección mínima del DTO de
 * ms-usuario; un campo nuevo allá no debe romper la deserialización aquí.
 *
 * <p>{@code aplicaciones}: a qué aplicaciones de la suite puede entrar la cuenta. ms-usuario es un directorio COMPARTIDO
 * (Proyectos y Clubes): una clave válida no basta, hay que tener {@code XRELLO}. Si el campo no llega (un ms-usuario
 * anterior) se trata como «ninguna»: se falla CERRADO.</p>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record UsuarioRemoto(Long id, String usuario, String nombres, String apellidos, String correo,
        List<String> aplicaciones) {

    public static final String APLICACION = "XRELLO";

    public UsuarioRemoto {
        aplicaciones = aplicaciones == null ? List.of() : List.copyOf(aplicaciones);
    }

    /** ¿Esta cuenta tiene acceso a Tesela Proyectos? */
    public boolean tieneAcceso() {
        return aplicaciones.contains(APLICACION);
    }
}
