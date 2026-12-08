package br.com.confirmia.assistente.equipe;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.cliente.SessaoDaEquipe;
import br.com.confirmia.assistente.atendimento.ProximoPassoDaEquipe;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.equipe.provisionamento.Aprovacao;
import br.com.confirmia.assistente.base.equipe.provisionamento.EtapasDaAtivacao;
import br.com.confirmia.assistente.base.equipe.provisionamento.FormularioDeAtivacao;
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
 * A fila de aprovação da equipe (spec C, C3, D10): lista os clientes {@code pendente} com o resumo do formulário, a ficha de um cadastro, aprovar e recusar. Só o membro da equipe na
 * instalação dela chega aqui (usuário do painel e sessão de acesso recebem {@code 403 "master"}). O "no máximo 5 por semana" só avisa: a fila mostra quantos foram aprovados nos últimos
 * 7 dias, e a rota não recusa o sexto. O motivo da recusa nunca sai da equipe (nem no e-mail à pessoa).
 */
@RestController
@NoPerfilAtendimento
class CadastrosDaEquipeController {

	private static final String ROTA = "/api/equipe/cadastros";
	private static final int MOTIVO_MINIMO = 3;
	private static final int MOTIVO_MAXIMO = 500;
	private static final int PLANO_MAXIMO = 60;

	private final Aprovacao aprovacao;
	private final ProximoPassoDaEquipe proximoPasso;
	private final EtapasDaAtivacao etapas;

	CadastrosDaEquipeController(Aprovacao aprovacao, ProximoPassoDaEquipe proximoPasso, EtapasDaAtivacao etapas) {
		this.etapas = etapas;
		this.aprovacao = aprovacao;
		this.proximoPasso = proximoPasso;
	}

	@GetMapping(ROTA)
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	Map<String, Object> fila() {
		var fila = aprovacao.fila();
		var saida = new LinkedHashMap<String, Object>();
		saida.put("aprovados_na_semana", fila.aprovadosNaSemana());
		saida.put("cadastros", fila.cadastros().stream().map(c -> resumo(c)).toList());
		return saida;
	}

	/** Spec K1, G3: os aprovados dos últimos 7 dias (os mesmos que a fila conta), com quem aprovou e quando, para chegar à ficha depois da decisão. */
	@GetMapping(ROTA + "/aprovados")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	Map<String, Object> aprovados() {
		var aprovados = aprovacao.aprovados();
		var saida = new LinkedHashMap<String, Object>();
		saida.put("aprovados_na_semana", aprovados.aprovadosNaSemana());
		saida.put("cadastros", aprovados.cadastros().stream().map(c -> {
			var item = resumo(c);
			item.put("aprovado_em", c.aprovadoEm());
			item.put("aprovado_por", c.aprovadoPor());
			return (Map<String, Object>) item;
		}).toList());
		return saida;
	}

	@GetMapping(ROTA + "/{id}")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	Map<String, Object> ficha(@PathVariable("id") String idBruto) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "id", idBruto, 1, Long.MAX_VALUE);
		erros.lancarSeHouver();
		var cadastro = aprovacao.ficha(Objects.requireNonNull(id));
		var saida = resumo(cadastro);
		saida.put("aprovado_em", cadastro.aprovadoEm());
		saida.put("aprovado_por", cadastro.aprovadoPor());
		// Spec K1, G4: o que a equipe ainda precisa fazer depois de aprovar (null quando não há)
		saida.put("proximo_passo", proximoPasso.de(cadastro));
		// Spec X, lote 2 (DXL2.3): as seis etapas da ativação, só para o cadastro aprovado
		saida.put("ativacao", cadastro.aprovadoEm() == null ? null : etapas.doCliente(cadastro.id(), "ativo".equals(cadastro.situacao())));
		saida.put("recusado_em", cadastro.recusadoEm());
		saida.put("motivo_da_recusa", cadastro.motivoDaRecusa());
		saida.put("respostas", cadastro.formulario().respostas());
		saida.put("aceites", cadastro.aceites().stream().map(a -> {
			var item = new LinkedHashMap<String, Object>();
			item.put("documento", a.documento());
			item.put("versao", a.versao());
			item.put("aceito_em", a.aceitoEm());
			item.put("origem", a.origem());
			return (Map<String, Object>) item;
		}).toList());
		saida.put("aprovados_na_semana", aprovacao.aprovadosNaSemana());
		// Spec U, D8: o mesmo WhatsApp em outro cadastro é aviso para a equipe, não bloqueio
		saida.put("whatsapp_em_outros_cadastros", aprovacao.comOMesmoWhatsapp(cadastro).stream().map(outro -> {
			var item = new LinkedHashMap<String, Object>();
			item.put("id", outro.id());
			item.put("nome", outro.nome());
			item.put("situacao", outro.situacao());
			return (Map<String, Object>) item;
		}).toList());
		return saida;
	}

	@PostMapping(ROTA + "/{id}/aprovar")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	@ComCorpoJson
	ResponseEntity<Map<String, Object>> aprovar(@PathVariable("id") String idBruto, HttpServletRequest requisicao,
			@RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "id", idBruto, 1, Long.MAX_VALUE);
		var corpoJson = Pydantic.corpoJson(requisicao, erros);
		String plano = null;
		if (corpoJson != null) {
			var base = Pydantic.loc("body");
			var obj = Pydantic.objeto(erros, base, corpoJson);
			if (obj != null) {
				if (obj.has("plano")) {
					plano = Pydantic.texto(erros, Pydantic.loc(base, "plano"), obj.get("plano"), true, 1, PLANO_MAXIMO, null);
				}
				else {
					Pydantic.faltando(erros, Pydantic.loc(base, "plano"));
				}
				Pydantic.extraProibido(erros, base, obj, Set.of("plano"));
			}
		}
		erros.lancarSeHouver();
		var decisao = aprovacao.aprovar(Objects.requireNonNull(id), doMembro(sessao), Objects.requireNonNull(plano));
		return resposta(decisao);
	}

	@PostMapping(ROTA + "/{id}/recusar")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	@ComCorpoJson
	ResponseEntity<Map<String, Object>> recusar(@PathVariable("id") String idBruto, HttpServletRequest requisicao,
			@RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "id", idBruto, 1, Long.MAX_VALUE);
		var corpoJson = Pydantic.corpoJson(requisicao, erros);
		String motivo = null;
		if (corpoJson != null) {
			var base = Pydantic.loc("body");
			var obj = Pydantic.objeto(erros, base, corpoJson);
			if (obj != null) {
				if (obj.has("motivo")) {
					motivo = Pydantic.texto(erros, Pydantic.loc(base, "motivo"), obj.get("motivo"), true, MOTIVO_MINIMO, MOTIVO_MAXIMO, null);
				}
				else {
					Pydantic.faltando(erros, Pydantic.loc(base, "motivo"));
				}
				Pydantic.extraProibido(erros, base, obj, Set.of("motivo"));
			}
		}
		erros.lancarSeHouver();
		var decisao = aprovacao.recusar(Objects.requireNonNull(id), doMembro(sessao), Objects.requireNonNull(motivo));
		return resposta(decisao);
	}

	private static SessaoDaEquipe doMembro(Sessao sessao) {
		var membro = sessao.equipe();
		if (membro == null || membro.comAcesso()) {
			throw new ErroHttp(403, CatalogoDePermissoes.MASTER);
		}
		return membro;
	}

	private static ResponseEntity<Map<String, Object>> resposta(Aprovacao.Decisao decisao) {
		var saida = new LinkedHashMap<String, Object>();
		saida.put("ok", true);
		saida.put("email_enviado", decisao.emailEnviado());
		return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(saida);
	}

	/** O que a fila mostra de cada cadastro: quem é, em que ponto está o formulário e o que ele diz do tamanho do cliente. */
	private static Map<String, Object> resumo(Aprovacao.Cadastro c) {
		var saida = new LinkedHashMap<String, Object>();
		saida.put("id", c.id());
		saida.put("nome", c.nome());
		saida.put("situacao", c.situacao());
		saida.put("origem", c.origem());
		saida.put("nicho", c.nicho());
		saida.put("criado_em", c.criadoEm());
		var responsavel = new LinkedHashMap<String, Object>();
		responsavel.put("nome", c.responsavel().nome());
		responsavel.put("email", c.responsavel().email());
		saida.put("responsavel", responsavel);
		var formulario = new LinkedHashMap<String, Object>();
		formulario.put("estado", c.formulario().estado().valor());
		formulario.put("enviado_em", c.formulario().enviadoEm());
		var respostas = c.formulario().respostas();
		var resumoDasRespostas = new LinkedHashMap<String, Object>();
		for (String campo : List.of(FormularioDeAtivacao.NOME_DA_CLINICA, FormularioDeAtivacao.CIDADE, FormularioDeAtivacao.CONVERSAS_POR_DIA)) {
			resumoDasRespostas.put(campo, respostas.get(campo));
		}
		formulario.put("resumo", resumoDasRespostas);
		saida.put("formulario", formulario);
		saida.put("aceites_em_dia", c.aceitesEmDia());
		saida.put("abaixo_do_criterio", c.abaixoDoCriterio());
		saida.put("base_da_ia_preenchida", c.baseDaIaPreenchida());
		return saida;
	}
}
