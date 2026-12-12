package br.com.confirmia.assistente.painel;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.config.Perfil;
import br.com.confirmia.assistente.base.config.Segredos;
import br.com.confirmia.assistente.numeros.evolution.ClienteEvolution;
import br.com.confirmia.assistente.painel.infra.RepositorioDoStatus;

/**
 * GET /api/status (rotas.py:1033): contadores de conversas e números pelo banco, o estado da conexão do número principal
 * (só no PESSOAL; no ATENDIMENTO é null e a Evolution nem é consultada), o perfil e o booleano outro_painel; no ATENDIMENTO, também {@code recursos}
 * (as chaves que o menu da equipe precisa saber, spec U3). Livre.
 */
@RestController
class StatusController {

	private static final Logger log = LoggerFactory.getLogger("assistente");
	private static final Set<String> ESTADOS = Set.of("open", "connecting", "close");
	private static final String INDISPONIVEL = "indisponivel";

	private final RepositorioDoStatus repositorio;
	private final ClienteEvolution evolution;
	private final Perfil perfil;
	private final Segredos segredos;
	/** Campo (e não parâmetro do construtor): a assinatura do construtor está na linha de base congelada da regra 2 do ArchUnit. */
	@Value("${assistente.suporte.ativo:false}")
	private boolean suporte;

	StatusController(RepositorioDoStatus repositorio, ClienteEvolution evolution, Perfil perfil, Segredos segredos) {
		this.repositorio = repositorio;
		this.evolution = evolution;
		this.perfil = perfil;
		this.segredos = segredos;
	}

	@GetMapping("/api/status")
	@ExigePermissao(funcao = CatalogoDePermissoes.LIVRE)
	Map<String, Object> status() {
		var contagem = repositorio.conversas();
		var conversas = new LinkedHashMap<String, Object>();
		conversas.put("total", contagem.total());
		conversas.put("autorizadas", contagem.autorizadas());
		conversas.put("pendentes", contagem.total() - contagem.autorizadas());
		var contagemDeNumeros = repositorio.numeros();
		var numeros = new LinkedHashMap<String, Object>();
		numeros.put("conectados", contagemDeNumeros.conectados());
		numeros.put("ativos", contagemDeNumeros.ativos());
		if (perfil.atendimento()) {
			// Spec X, lote 4, X14: o topo diz quantos estão desativados; o PESSOAL segue com as duas chaves de sempre
			numeros.put("desativados", contagemDeNumeros.desativados());
		}
		var evolucao = new LinkedHashMap<String, Object>();
		evolucao.put("estado", estadoDaEvolution());
		var corpo = new LinkedHashMap<String, Object>();
		corpo.put("evolution", evolucao);
		corpo.put("conversas", conversas);
		corpo.put("ultima_mensagem_em", contagem.ultimaMensagemEm());
		corpo.put("numeros", numeros);
		corpo.put("perfil", perfil.nome());
		corpo.put("outro_painel", OutroPainel.ligado(segredos.painelMasterSecret(), segredos.painelOutroUrl(),
				segredos.jwtSecret()));
		if (perfil.atendimento()) {
			// Spec U3, D12: o menu da equipe só mostra Clientes com a chave do suporte ligada (desligada, a lista dá 404). O PESSOAL não ganha o campo.
			corpo.put("recursos", Map.of("suporte", suporte));
		}
		return corpo;
	}

	/** O painel mostra uma conexão só, a do número principal. Qualquer falha ou estado desconhecido é "indisponivel". */
	private String estadoDaEvolution() {
		if (perfil.atendimento()) {
			return null;
		}
		var principal = repositorio.instanciaDoPrincipal();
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
