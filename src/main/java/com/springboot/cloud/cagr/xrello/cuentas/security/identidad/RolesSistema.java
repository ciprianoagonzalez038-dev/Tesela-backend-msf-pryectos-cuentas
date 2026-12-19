package com.springboot.cloud.cagr.xrello.cuentas.security.identidad;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import com.springboot.cloud.cagr.xrello.cuentas.repository.UsuarioRepository;
import com.springboot.cloud.cagr.xrello.cuentas.repository.UsuarioRolSistemaRepository;

/**
 * PUNTO UNICO de resolucion de los roles de SISTEMA ({@code SOPORTE}, {@code AUDITOR}) por el id del usuario local ya resuelto, nunca del token.
 *
 * <p><b>Dos fuentes, en transicion (aditiva):</b> la tabla local ({@code cta_usuario_rol_sistema}, como siempre) Y el directorio de la suite (ms-usuario: los
 * roles del catalogo de la aplicacion XRELLO, asignados desde la consola, V18 de ms-usuario). Se UNEN: lo que ya funcionaba no cambia, y un rol asignado en el
 * directorio tambien cuenta. La tabla local queda deprecada: cuando las asignaciones se migren al directorio se retira, y entonces el directorio sera la unica
 * fuente (cambia solo este cuerpo; ni {@code SecurityConfig}, ni los {@code @PreAuthorize}, ni {@code UsuarioActual} se enteran).</p>
 *
 * <p><b>Rendimiento y fallo:</b> esto se resuelve en CADA peticion autenticada, asi que el resultado del directorio se guarda 30 s por usuario (revocar un rol
 * surte efecto en &lt;= 30 s). Si ms-usuario no responde se degrada a solo la tabla local (nunca se agregan roles que no se pudieron confirmar) y el fallo no se
 * cachea. Una cuenta sin identidad del directorio (sin {@code subjectExterno} numerico) no consulta nada.</p>
 *
 * <p>Roles de PROYECTO (OWNER/ADMIN/MIEMBRO/OBSERVADOR) no pasan por aqui: se resuelven por peticion en {@code AccesoProyecto}.</p>
 */
@Component
public class RolesSistema {

    private static final Logger log = LoggerFactory.getLogger(RolesSistema.class);
    private static final String PREFIJO = "ROLE_";
    private static final Set<String> CODIGOS_DE_SISTEMA = Set.of("SOPORTE", "AUDITOR");
    private static final long VIGENCIA_CACHE_MS = 30_000;
    private static final int MAX_CACHE = 10_000;

    private record Cacheado(List<String> roles, long vence) {
    }

    private final UsuarioRolSistemaRepository usuarioRolSistemaRepository;
    private final UsuarioRepository usuarioRepository;
    private final UsuarioDirectorioPort directorio;
    private final boolean desdeDirectorio;
    private final ConcurrentHashMap<Long, Cacheado> cache = new ConcurrentHashMap<>();

    public RolesSistema(UsuarioRolSistemaRepository usuarioRolSistemaRepository, UsuarioRepository usuarioRepository, UsuarioDirectorioPort directorio,
            @Value("${app.roles-sistema.desde-directorio:true}") boolean desdeDirectorio) {
        this.usuarioRolSistemaRepository = usuarioRolSistemaRepository;
        this.usuarioRepository = usuarioRepository;
        this.directorio = directorio;
        this.desdeDirectorio = desdeDirectorio;
    }

    public List<GrantedAuthority> autoridadesDe(Long usuarioId) {
        Set<String> codigos = new LinkedHashSet<>(usuarioRolSistemaRepository.findCodigosRolByUsuarioId(usuarioId));
        if (desdeDirectorio) {
            codigos.addAll(delDirectorio(usuarioId));
        }
        return codigos.stream().<GrantedAuthority>map(codigo -> new SimpleGrantedAuthority(PREFIJO + codigo)).toList();
    }

    private List<String> delDirectorio(Long usuarioId) {
        long ahora = System.currentTimeMillis();
        Cacheado c = cache.get(usuarioId);
        if (c != null && c.vence() > ahora) {
            return c.roles();
        }
        Long directorioId = usuarioRepository.findById(usuarioId).map(u -> idDelDirectorio(u.getSubjectExterno())).orElse(null);
        if (directorioId == null) {
            return List.of(); // cuenta sin identidad del directorio: no hay nada que consultar (y no se cachea: es barato)
        }
        try {
            // Lista blanca: del directorio solo se aceptan los roles de SISTEMA que Xrello conoce; cualquier otro codigo del catalogo (p. ej. uno creado
            // desde la consola) NO se convierte en una autoridad ROLE_<codigo>.
            List<String> roles = directorio.rolesEnAplicacion(directorioId, "XRELLO").stream().filter(CODIGOS_DE_SISTEMA::contains).distinct().toList();
            if (cache.size() >= MAX_CACHE) {
                cache.clear();
            }
            cache.put(usuarioId, new Cacheado(roles, ahora + VIGENCIA_CACHE_MS));
            return roles;
        } catch (RuntimeException ex) {
            // Falla cerrado hacia ARRIBA: sin confirmacion no se suma ningun rol; las autoridades de la tabla local se conservan.
            log.warn("No se pudieron consultar los roles de sistema en ms-usuario para el usuario local {}: {}", usuarioId, ex.getMessage());
            return List.of();
        }
    }

    private static Long idDelDirectorio(String subjectExterno) {
        if (!StringUtils.hasText(subjectExterno) || !subjectExterno.chars().allMatch(Character::isDigit)) {
            return null;
        }
        try {
            return Long.valueOf(subjectExterno);
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}
