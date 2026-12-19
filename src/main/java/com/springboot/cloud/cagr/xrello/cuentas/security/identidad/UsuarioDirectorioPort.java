package com.springboot.cloud.cagr.xrello.cuentas.security.identidad;

import java.util.Optional;

import com.springboot.cloud.cagr.xrello.cuentas.exception.EmailYaRegistradoException;

/**
 * Puerto hacia el directorio centralizado de identidades (ms-usuario) — ver
 * {@link UsuarioDirectorioClient} (implementación real, HTTP) y el doble de prueba usado en los
 * tests de integración (perfil {@code test}, sin Eureka ni red real).
 */
public interface UsuarioDirectorioPort {

    /** Vacío si las credenciales son inválidas (nunca revela cuál de las dos falló). */
    Optional<UsuarioRemoto> autenticar(String usuario, String clave);

    /**
     * Da de alta la identidad canónica, SIN clave usable (ver Javadoc de
     * {@code security.RegistroService}) — queda {@code activo=false} hasta
     * {@link #verificarCorreo}. {@code usuario} y {@code correo} son el mismo valor (el correo
     * que escribió la persona).
     *
     * @throws EmailYaRegistradoException si el correo/usuario ya existe
     */
    UsuarioRemoto crear(String usuario, String correo, String nombres);

    /** Perfil vigente por id (incluye a qué aplicaciones entra la cuenta). Vacío si ya no existe o está inactiva. */
    Optional<UsuarioRemoto> perfil(Long id);

    /**
     * Roles que el directorio le asigna a la persona EN una aplicación de la suite (hoy se usa con {@code XRELLO} para los roles de SISTEMA: SOPORTE, AUDITOR).
     * Lista vacía si no tiene ninguno, la cuenta o la aplicación están inactivas, o ms-usuario no lo distingue (responde 403). Lanza si ms-usuario no responde:
     * quien llama decide cómo degradar. Por defecto vacío (los dobles de prueba no tienen directorio).
     */
    default java.util.List<String> rolesEnAplicacion(Long directorioId, String aplicacion) {
        return java.util.List.of();
    }

    /**
     * Consume el token del enlace de verificacion de correo (alta con {@code activo=false}, ver
     * {@link #crear}), fija {@code nuevaClave} como la PRIMERA clave real de la cuenta y la
     * activa en ms-usuario.
     *
     * @return la identidad ya activada, para iniciar sesion de inmediato
     * @throws com.springboot.cloud.cagr.xrello.cuentas.exception.RecursoNoEncontradoException si
     *         el token no existe
     * @throws com.springboot.cloud.cagr.xrello.cuentas.exception.TokenVerificacionVencidoException
     *         si el token vencio
     */
    UsuarioRemoto verificarCorreo(String token, String nuevaClave);

    /**
     * Solicita el envio del correo de reseteo de clave. SIEMPRE "tiene exito" para el llamante
     * (nunca revela si el correo tiene cuenta, ver {@code AutenticacionServiceImpl} de ms-usuario).
     */
    void solicitarReseteoClave(String correo);

    /**
     * Consume el token del enlace de reseteo de clave y fija {@code nuevaClave}.
     *
     * @return la identidad con la clave ya actualizada, para iniciar sesion de inmediato
     * @throws com.springboot.cloud.cagr.xrello.cuentas.exception.RecursoNoEncontradoException si
     *         el token no existe
     * @throws com.springboot.cloud.cagr.xrello.cuentas.exception.TokenReseteoClaveVencidoException
     *         si el token vencio
     */
    UsuarioRemoto confirmarReseteoClave(String token, String nuevaClave);
}
