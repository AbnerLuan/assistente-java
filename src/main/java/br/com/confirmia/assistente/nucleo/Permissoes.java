package br.com.confirmia.assistente.nucleo;

import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Permissões dos usuários por função (permissoes.py): lidas do banco a cada pedido. Só vale linha de função que
 * está no catálogo e com nível que a função tem; o dono pode tudo. O catálogo cresce com as rotas migradas.
 */
@Component
public class Permissoes {

	private static final List<String> NIVEIS = List.of("ver", "editar");
	/** função -> níveis que dá para conceder (os mesmos de permissoes.CATALOGO) */
	private static final Map<String, List<String>> CATALOGO = Map.of("logs", List.of("ver"), "numeros",
			List.of("ver", "editar"));

	private final JdbcClient jdbc;

	Permissoes(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** Confere a sessão contra a função/nível; lança o 403 do Python (detalhe = a função, ou "trocar_senha"). */
	public void conferir(Sessao sessao, String funcao, String nivelExigido) {
		if (sessao.dono()) {
			return;
		}
		if (sessao.trocarSenha()) {
			throw new ErroHttp(403, "trocar_senha");
		}
		if (!basta(nivelDoUsuario(sessao.usuarioId(), funcao), nivelExigido)) {
			throw new ErroHttp(403, funcao);
		}
	}

	private String nivelDoUsuario(long usuarioId, String funcao) {
		if (!CATALOGO.containsKey(funcao)) {
			return null;
		}
		return jdbc.sql("SELECT nivel FROM painel_permissao WHERE usuario_id = ? AND funcao = ?")
			.params(usuarioId, funcao)
			.query(String.class)
			.optional()
			.filter(nivel -> CATALOGO.get(funcao).contains(nivel))
			.orElse(null);
	}

	static boolean basta(String nivelDoUsuario, String nivelExigido) {
		if (nivelDoUsuario == null || !NIVEIS.contains(nivelDoUsuario)) {
			return false;
		}
		return NIVEIS.indexOf(nivelDoUsuario) >= NIVEIS.indexOf(nivelExigido);
	}
}
