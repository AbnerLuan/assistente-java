package br.com.confirmia.assistente.equipe.leads;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.cliente.PapelDaEquipe;
import br.com.confirmia.assistente.base.cliente.SessaoDaEquipe;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.equipe.leads.ConversaComOLead;
import br.com.confirmia.assistente.base.equipe.leads.Lead;
import br.com.confirmia.assistente.base.equipe.leads.LeadsDoSite;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes;
import br.com.confirmia.assistente.base.seguranca.ComCorpoJson;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.seguranca.Sessao;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;
import jakarta.servlet.http.HttpServletRequest;

/**
 * A tela "Leads do site" da equipe (spec LD, LD3): lista com filtros, mudar status e nota, abrir a conversa (só monta o link {@code wa.me}: quem envia é a pessoa da equipe, no
 * WhatsApp dela), cadastrar à mão e apagar. Só o membro da equipe na instalação dela chega aqui (usuário do painel e sessão de acesso recebem {@code 403 "master"}); apagar é só do
 * dono ({@code 403 "administrador"} aos demais, pedido do titular, LGPD art. 18). A auditoria das escritas é a de sempre e nunca leva corpo.
 */
@RestController
@NoPerfilAtendimento
class LeadsDaEquipeController {

	private static final java.util.regex.Pattern VIRGULA = java.util.regex.Pattern.compile(",");
	private static final String ROTA = "/api/equipe/leads";
	private static final String ADMINISTRADOR = "administrador";
	private static final int BUSCA_MAXIMA = 60;
	private static final int MAXIMO_DE_DIAS = 3650;

	private final LeadsDoSite leads;

	LeadsDaEquipeController(LeadsDoSite leads) {
		this.leads = leads;
	}

	@GetMapping(ROTA)
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	Map<String, Object> listar(HttpServletRequest requisicao, @RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		var membro = doMembro(sessao);
		var erros = new Erros();
		List<String> status = statusDaConsulta(requisicao, erros);
		String nicho = Pydantic.literalDaConsulta(requisicao, erros, "nicho", br.com.confirmia.assistente.base.equipe.leads.PedidoDeLead.NICHOS);
		Long dias = Pydantic.inteiroDaConsulta(requisicao, erros, "dias", 1, MAXIMO_DE_DIAS);
		String busca = Pydantic.textoDaConsulta(requisicao, erros, "busca", BUSCA_MAXIMA);
		Long pagina = Pydantic.inteiroDaConsulta(requisicao, erros, "pagina", 1, Integer.MAX_VALUE / LeadsDoSite.POR_PAGINA);
		erros.lancarSeHouver();
		var resultado = leads.listar(status, nicho, dias == null ? null : dias.intValue(), busca, pagina == null ? 1 : pagina.intValue());
		String quem = primeiroNome(membro);
		var saida = new LinkedHashMap<String, Object>();
		saida.put("leads", resultado.leads().stream().map(l -> saida(l, quem)).toList());
		saida.put("total", resultado.total());
		saida.put("pagina", resultado.pagina());
		saida.put("por_pagina", LeadsDoSite.POR_PAGINA);
		saida.put("novos", resultado.novos());
		return saida;
	}

	@PostMapping(ROTA)
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	@ComCorpoJson
	ResponseEntity<Map<String, Object>> cadastrar(HttpServletRequest requisicao, @RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		var membro = doMembro(sessao);
		var erros = new Erros();
		var corpoJson = Pydantic.corpoJson(requisicao, erros);
		var pedido = corpoJson == null ? null : ModelosDosLeads.lerAMao(corpoJson, erros);
		erros.lancarSeHouver();
		var lead = leads.cadastrarAMao(Objects.requireNonNull(pedido), membro.membroId());
		return ResponseEntity.status(HttpStatus.CREATED).contentType(MediaType.APPLICATION_JSON).body(saida(lead, primeiroNome(membro)));
	}

	@PatchMapping(ROTA + "/{id}")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	@ComCorpoJson
	Map<String, Object> alterar(@PathVariable("id") String idBruto, HttpServletRequest requisicao, @RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		var membro = doMembro(sessao);
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "id", idBruto, 1, Long.MAX_VALUE);
		var corpoJson = Pydantic.corpoJson(requisicao, erros);
		var mudanca = corpoJson == null ? null : ModelosDosLeads.lerMudanca(corpoJson, erros);
		erros.lancarSeHouver();
		var lead = leads.alterar(Objects.requireNonNull(id), Objects.requireNonNull(mudanca), membro.membroId());
		return saida(lead, primeiroNome(membro));
	}

	@PostMapping(ROTA + "/{id}/abrir-conversa")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	Map<String, Object> abrirConversa(@PathVariable("id") String idBruto, @RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		var membro = doMembro(sessao);
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "id", idBruto, 1, Long.MAX_VALUE);
		erros.lancarSeHouver();
		var lead = leads.abrirConversa(Objects.requireNonNull(id), membro.membroId());
		var saida = new LinkedHashMap<String, Object>();
		saida.put("link_conversa", ConversaComOLead.link(lead.whatsapp(), lead.nome(), primeiroNome(membro)));
		saida.put("status", lead.status());
		return saida;
	}

	@DeleteMapping(ROTA + "/{id}")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	ResponseEntity<Void> apagar(@PathVariable("id") String idBruto, @RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		var membro = doMembro(sessao);
		if (membro.papel() != PapelDaEquipe.DONO) {
			throw new ErroHttp(403, ADMINISTRADOR);
		}
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "id", idBruto, 1, Long.MAX_VALUE);
		erros.lancarSeHouver();
		leads.apagar(Objects.requireNonNull(id));
		return ResponseEntity.noContent().build();
	}

	// --- ajudas ---

	private static SessaoDaEquipe doMembro(Sessao sessao) {
		var membro = sessao.equipe();
		if (membro == null || membro.comAcesso()) {
			throw new ErroHttp(403, CatalogoDePermissoes.MASTER);
		}
		return membro;
	}

	/** Os status do filtro: um ou vários separados por vírgula ({@code novo,em_contato}); fora da lista, {@code 422}. Sem o parâmetro, todos. */
	private static List<String> statusDaConsulta(HttpServletRequest requisicao, Erros erros) {
		String bruto = requisicao.getParameter("status");
		var saida = new ArrayList<String>();
		if (bruto == null || bruto.isBlank()) {
			return saida;
		}
		for (String item : VIRGULA.splitAsStream(bruto).toList()) {
			String valor = item.strip();
			if (!ModelosDosLeads.STATUS.contains(valor)) {
				erros.adicionar(Pydantic.loc("query", "status"), "Input should be 'novo', 'em_contato', 'virou_cliente' or 'perdido'");
				return List.of();
			}
			if (!saida.contains(valor)) {
				saida.add(valor);
			}
		}
		return saida;
	}

	private String primeiroNome(SessaoDaEquipe membro) {
		return leads.primeiroNomeDoMembro(membro.membroId(), membro.login());
	}

	private static String instante(OffsetDateTime momento) {
		return momento.toInstant().toString();
	}

	private static Map<String, Object> saida(Lead l, String quem) {
		var s = new LinkedHashMap<String, Object>();
		s.put("id", l.id());
		s.put("nome", l.nome());
		s.put("whatsapp", l.whatsapp());
		s.put("nicho", l.nicho());
		s.put("volume", l.volume());
		s.put("pagina", l.pagina());
		s.put("campanha", l.campanha());
		s.put("status", l.status());
		s.put("motivo_perda", l.motivoPerda());
		s.put("nota", l.nota());
		s.put("envios", l.envios());
		s.put("politica_versao", l.politicaVersao());
		s.put("criado_em", instante(l.criadoEm()));
		s.put("atualizado_em", instante(l.atualizadoEm()));
		s.put("primeiro_contato_em", l.primeiroContatoEm() == null ? null : instante(l.primeiroContatoEm()));
		s.put("link_conversa", ConversaComOLead.link(l.whatsapp(), l.nome(), quem));
		return s;
	}
}
