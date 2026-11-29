package br.com.confirmia.assistente.atendimento.painel;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.atendimento.ContatosIgnorados;
import br.com.confirmia.assistente.atendimento.ConversaDoModulo;
import br.com.confirmia.assistente.atendimento.painel.infra.ConsultaDoPainel;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.seguranca.ComCorpoJson;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.seguranca.Permissoes;
import br.com.confirmia.assistente.base.seguranca.Sessao;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;
import br.com.confirmia.assistente.numeros.NumerosDoPerfil;
import jakarta.servlet.http.HttpServletRequest;
import tools.jackson.databind.JsonNode;

/**
 * Os números que a IA não responde (spec G, G3): a lista por número conectado e a configuração de uma conversa (apelido e "IA responde"), que grava na mesma
 * lista. Tudo por {@code numero_id} (garantia 2); o cliente só enxerga a lista dele (RLS). Erro de campo: 422 no formato do corpo ({@code loc} em
 * {@code body.contato} ou {@code body.apelido}).
 */
@RestController
@NoPerfilAtendimento
class IgnoradosDaIaController {

	private static final String ROTA_DO_NUMERO = "/api/atendimento/numeros/{numero_id}/ignorados";
	private static final String ROTA_DA_CONVERSA = "/api/atendimento/conversas/{conversa_id}/configuracao";
	private static final long MAIOR_ID = Long.MAX_VALUE;

	private final ContatosIgnorados ignorados;
	private final NumerosDoPerfil doPerfil;
	private final ConsultaDoPainel consulta;
	private final Permissoes permissoes;

	IgnoradosDaIaController(ContatosIgnorados ignorados, NumerosDoPerfil doPerfil, ConsultaDoPainel consulta, Permissoes permissoes) {
		this.ignorados = ignorados;
		this.doPerfil = doPerfil;
		this.consulta = consulta;
		this.permissoes = permissoes;
	}

	private static Map<String, Object> saida(ContatosIgnorados.Ignorado i) {
		var m = new LinkedHashMap<String, Object>();
		m.put("numero_id", i.numeroId());
		m.put("contato", i.contato());
		m.put("apelido", i.apelido());
		m.put("criado_em", i.criadoEm());
		return m;
	}

	private static String quem(HttpServletRequest requisicao) {
		var sessao = (Sessao) requisicao.getAttribute(Sessao.ATRIBUTO);
		return sessao == null || sessao.usuarioId() == null || sessao.login() == null ? Sessao.LOGIN_MASTER : sessao.login();
	}

	// --- a lista do número ---

	@GetMapping(ROTA_DO_NUMERO)
	@SoNoAtendimento
	@ExigePermissao(funcao = "atendimento_bloqueios", nivel = "ver")
	List<Map<String, Object>> listar(@PathVariable("numero_id") String idBruto) {
		long id = numeroDoCaminho(idBruto);
		doPerfil.numeroExistente(id);
		var saida = new ArrayList<Map<String, Object>>();
		ignorados.listar(id).forEach(i -> saida.add(saida(i)));
		return saida;
	}

	private static long numeroDoCaminho(String bruto) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "numero_id", bruto, 1, MAIOR_ID);
		erros.lancarSeHouver();
		return id;
	}

	@PostMapping(ROTA_DO_NUMERO)
	@SoNoAtendimento
	@ExigePermissao(funcao = "atendimento_bloqueios", nivel = "editar")
	@ComCorpoJson
	ResponseEntity<Map<String, Object>> incluir(@PathVariable("numero_id") String idBruto, HttpServletRequest requisicao) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "numero_id", idBruto, 1, MAIOR_ID);
		JsonNode corpo = Pydantic.objeto(erros, Pydantic.loc("body"), Pydantic.corpoJson(requisicao, erros));
		String contato = "";
		String apelido = "";
		if (corpo != null) {
			Pydantic.extraProibido(erros, Pydantic.loc("body"), corpo, Set.of("contato", "apelido"));
			var locContato = Pydantic.loc("body", "contato");
			if (!corpo.has("contato")) {
				Pydantic.faltando(erros, locContato);
			}
			else {
				contato = Pydantic.texto(erros, locContato, corpo.get("contato"), true, null, 200, null);
			}
			JsonNode no = corpo.get("apelido");
			if (no != null && !no.isNull()) {
				apelido = Pydantic.texto(erros, Pydantic.loc("body", "apelido"), no, true, null, null, null);
			}
		}
		erros.lancarSeHouver();
		doPerfil.numeroExistente(id);
		try {
			String forma = ContatosIgnorados.normalizar(contato);
			String limpo = ContatosIgnorados.normalizarApelido(apelido);
			var incluido = ignorados.incluir(id, forma, limpo, quem(requisicao));
			return ResponseEntity.status(HttpStatus.CREATED).contentType(MediaType.APPLICATION_JSON).body(saida(incluido));
		}
		catch (ContatosIgnorados.Invalido invalido) {
			erros.adicionar(Pydantic.loc("body", invalido.campo()), invalido.mensagem());
		}
		catch (ContatosIgnorados.Repetido repetido) {
			erros.adicionar(Pydantic.loc("body", ContatosIgnorados.CONTATO), ContatosIgnorados.Repetido.MENSAGEM);
		}
		catch (ContatosIgnorados.ListaCheia cheia) {
			erros.adicionar(Pydantic.loc("body", ContatosIgnorados.CONTATO), ContatosIgnorados.ListaCheia.MENSAGEM);
		}
		erros.lancarSeHouver();
		throw new IllegalStateException("inalcançável");
	}

	@DeleteMapping(ROTA_DO_NUMERO + "/{contato}")
	@SoNoAtendimento
	@ExigePermissao(funcao = "atendimento_bloqueios", nivel = "editar")
	Map<String, Object> remover(@PathVariable("numero_id") String idBruto, @PathVariable("contato") String contatoBruto) {
		long id = numeroDoCaminho(idBruto);
		doPerfil.numeroExistente(id);
		// O caminho traz a forma guardada (a que a lista devolve), como o contatoDoJid: nada de supor Brasil (um +1 415... tem 11 dígitos)
		if (!ContatosIgnorados.formaGuardada(contatoBruto) || !ignorados.remover(id, contatoBruto)) {
			throw new ErroHttp(404, "Este número não está na lista");
		}
		return Map.of("ok", true);
	}

	// --- a configuração da conversa ---

	@PutMapping(ROTA_DA_CONVERSA)
	@SoNoAtendimento
	@ExigePermissao(funcao = "atendimento_conversas", nivel = "editar")
	@ComCorpoJson
	Map<String, Object> configurar(@PathVariable("conversa_id") String idBruto, HttpServletRequest requisicao) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "conversa_id", idBruto, 1, MAIOR_ID);
		JsonNode corpo = Pydantic.objeto(erros, Pydantic.loc("body"), Pydantic.corpoJson(requisicao, erros));
		boolean mudaApelido = false;
		String apelido = "";
		Boolean iaResponde = null;
		if (corpo != null) {
			Pydantic.extraProibido(erros, Pydantic.loc("body"), corpo, Set.of("apelido", "ia_responde"));
			if (corpo.has("apelido")) {
				mudaApelido = true;
				JsonNode no = corpo.get("apelido");
				if (!no.isNull()) {
					apelido = Pydantic.texto(erros, Pydantic.loc("body", "apelido"), no, true, null, null, null);
				}
			}
			if (corpo.has("ia_responde")) {
				iaResponde = Pydantic.booleano(erros, Pydantic.loc("body", "ia_responde"), corpo.get("ia_responde"));
			}
			if (!mudaApelido && iaResponde == null && erros.tamanho() == 0) {
				erros.adicionar(Pydantic.loc("body"), "Informe apelido ou ia_responde");
			}
		}
		// "IA responde" grava na lista "Não é cliente": é a função das listas (atendimento_bloqueios), não só a das conversas (spec O, O3); o apelido segue sendo da conversa
		if (iaResponde != null && requisicao.getAttribute(Sessao.ATRIBUTO) instanceof Sessao sessao) {
			permissoes.conferir(sessao, "PUT", ROTA_DA_CONVERSA, "atendimento_bloqueios", "editar");
		}
		erros.lancarSeHouver();
		ConversaDoModulo conversa = consulta.conversaParaEnvio(id);
		if (conversa == null) {
			throw new ErroHttp(404, ConsultaDoPainel.NAO_ENCONTRADA);
		}
		try {
			String limpo = mudaApelido ? ContatosIgnorados.normalizarApelido(apelido) : "";
			ignorados.configurarConversa(id, conversa.numeroId(), conversa.jid(), mudaApelido, limpo, iaResponde, quem(requisicao));
		}
		catch (ContatosIgnorados.Invalido invalido) {
			// o contato da conversa não serve (não é de uma pessoa): o campo do corpo que pediu a mudança é o "ia_responde"
			String campo = ContatosIgnorados.APELIDO.equals(invalido.campo()) || iaResponde == null ? ContatosIgnorados.APELIDO : "ia_responde";
			erros.adicionar(Pydantic.loc("body", campo), invalido.mensagem());
		}
		catch (ContatosIgnorados.ListaCheia cheia) {
			erros.adicionar(Pydantic.loc("body", "ia_responde"), ContatosIgnorados.ListaCheia.MENSAGEM);
		}
		erros.lancarSeHouver();
		return consulta.conversa(id).orElseThrow(() -> new ErroHttp(404, ConsultaDoPainel.NAO_ENCONTRADA));
	}
}
