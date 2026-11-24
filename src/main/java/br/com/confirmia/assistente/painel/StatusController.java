package br.com.confirmia.assistente.painel;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.config.Perfil;
import br.com.confirmia.assistente.base.config.Segredos;
import br.com.confirmia.assistente.numeros.evolution.ClienteEvolution;

/**
 * GET /api/status (rotas.py:1033): contadores de conversas e números pelo banco, o estado da conexão do número principal
 * (só no PESSOAL; no ATENDIMENTO é null e a Evolution nem é consultada), o perfil e o booleano outro_painel. Livre.
 */
@RestController
class StatusController {

	private static final Logger log = LoggerFactory.getLogger("assistente");
	private static final Set<String> ESTADOS = Set.of("open", "connecting", "close");
	private static final String INDISPONIVEL = "indisponivel";

	private final JdbcClient jdbc;
	private final ClienteEvolution evolution;
	private final Perfil perfil;
	private final Segredos segredos;

	StatusController(JdbcClient jdbc, ClienteEvolution evolution, Perfil perfil, Segredos segredos) {
		this.jdbc = jdbc;
		this.evolution = evolution;
		this.perfil = perfil;
		this.segredos = segredos;
	}

	@GetMapping("/api/status")
	@ExigePermissao(funcao = CatalogoDePermissoes.LIVRE)
	Map<String, Object> status() {
		var conversas = new LinkedHashMap<String, Object>();
		String[] ultima = new String[1];
		jdbc.sql("SELECT count(*) AS total, coalesce(sum(CASE WHEN autorizada THEN 1 ELSE 0 END), 0) AS autorizadas, "
				+ "max(ultima_mensagem_em) AS ultima FROM conversa").query((rs, i) -> {
					long total = rs.getLong("total");
					long autorizadas = rs.getLong("autorizadas");
					conversas.put("total", total);
					conversas.put("autorizadas", autorizadas);
					conversas.put("pendentes", total - autorizadas);
					ultima[0] = rs.getString("ultima");
					return total;
				}).single();
		var numeros = new LinkedHashMap<String, Object>();
		jdbc.sql("SELECT count(*) AS ativos, coalesce(sum(CASE WHEN status = 'conectado' THEN 1 ELSE 0 END), 0) AS conectados FROM numero WHERE ativo = 1")
				.query((rs, i) -> {
					numeros.put("conectados", rs.getLong("conectados"));
					numeros.put("ativos", rs.getLong("ativos"));
					return 0;
				})
				.single();
		var evolucao = new LinkedHashMap<String, Object>();
		evolucao.put("estado", estadoDaEvolution());
		var corpo = new LinkedHashMap<String, Object>();
		corpo.put("evolution", evolucao);
		corpo.put("conversas", conversas);
		corpo.put("ultima_mensagem_em", ultima[0]);
		corpo.put("numeros", numeros);
		corpo.put("perfil", perfil.nome());
		corpo.put("outro_painel", OutroPainel.ligado(segredos.painelMasterSecret(), segredos.painelOutroUrl(),
				segredos.jwtSecret()));
		return corpo;
	}

	/** O painel mostra uma conexão só, a do número principal. Qualquer falha ou estado desconhecido é "indisponivel". */
	private String estadoDaEvolution() {
		if (perfil.atendimento()) {
			return null;
		}
		var principal = jdbc.sql("SELECT instancia FROM numero WHERE principal = 1").query(String.class).optional();
		if (principal.isEmpty() || !perfil.daInstancia(principal.get())) {
			return INDISPONIVEL;
		}
		try {
			String estado = evolution.estadoParaOStatus(principal.get());
			return ESTADOS.contains(estado) ? estado : INDISPONIVEL;
		}
		catch (RuntimeException falha) {
			log.warn("Estado da conexão indisponível: {}", falha.getClass().getSimpleName());
			return INDISPONIVEL;
		}
	}
}
