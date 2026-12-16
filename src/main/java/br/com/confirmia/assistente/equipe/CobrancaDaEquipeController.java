package br.com.confirmia.assistente.equipe;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.Objects;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.auditoria.Auditoria;
import br.com.confirmia.assistente.base.cliente.SessaoDaEquipe;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.equipe.cobranca.Cobranca;
import br.com.confirmia.assistente.base.equipe.cobranca.PrecosDosPlanos;
import br.com.confirmia.assistente.base.equipe.cobranca.asaas.CheckoutDoAsaas;
import br.com.confirmia.assistente.base.equipe.cobranca.asaas.LigacaoNoAsaas;
import br.com.confirmia.assistente.base.equipe.cobranca.asaas.SincronizacaoDoAsaas;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.json.JsonDoPythonLido;
import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes;
import br.com.confirmia.assistente.base.seguranca.ComCorpoJson;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.seguranca.Sessao;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;
import jakarta.servlet.http.HttpServletRequest;

/**
 * As rotas da cobrança da equipe (spec A, A1 e A2): os planos e os preços, a assinatura de um cliente com as condições, a baixa manual, suspender, reativar e cancelar, a prévia da
 * régua e a ligação com o Asaas. Só o membro da equipe na instalação dele (usuário do painel e sessão de acesso recebem {@code 403 "master"}); só no ATENDIMENTO. As rotas do Asaas
 * respondem {@code 404} com a chave {@code assistente.cobranca.asaas.ativo} desligada.
 */
@RestController
@NoPerfilAtendimento
class CobrancaDaEquipeController {

	private static final String CLIENTE = "/api/equipe/clientes/{id}";
	private static final String ROTA_DO_ANUAL = "/api/equipe/planos/{codigo}#anual_no_cartao";

	private final Cobranca cobranca;
	private final PrecosDosPlanos planos;
	private final ObjectProvider<LigacaoNoAsaas> ligacao;
	private final ObjectProvider<CheckoutDoAsaas> checkout;
	private final ObjectProvider<SincronizacaoDoAsaas> sincronizacao;
	private final Clock relogio;
	private final Auditoria auditoria;

	CobrancaDaEquipeController(Cobranca cobranca, PrecosDosPlanos planos, ObjectProvider<LigacaoNoAsaas> ligacao,
			ObjectProvider<CheckoutDoAsaas> checkout, ObjectProvider<SincronizacaoDoAsaas> sincronizacao,
			Clock relogio, Auditoria auditoria) {
		this.checkout = checkout;
		this.auditoria = auditoria;
		this.cobranca = cobranca;
		this.planos = planos;
		this.ligacao = ligacao;
		this.sincronizacao = sincronizacao;
		this.relogio = relogio;
	}

	private static Cobranca.Quem quem(Sessao sessao) {
		SessaoDaEquipe membro = sessao.equipe();
		if (membro == null || membro.comAcesso()) {
			throw new ErroHttp(403, CatalogoDePermissoes.MASTER);
		}
		return new Cobranca.Quem(membro.membroId(), membro.login());
	}

	private static long id(Erros erros, String bruto) {
		Long id = Pydantic.inteiroDoCaminho(erros, "id", bruto, 1, Long.MAX_VALUE);
		erros.lancarSeHouver();
		return Objects.requireNonNull(id);
	}

	private static ResponseEntity<Map<String, Object>> json(HttpStatus status, Map<String, Object> corpo) {
		return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON).body(corpo);
	}

	// --- planos e preços ---

	@GetMapping("/api/equipe/planos")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	List<Map<String, Object>> listarPlanos() {
		return planos.listar();
	}

	@PostMapping("/api/equipe/planos")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	@ComCorpoJson
	ResponseEntity<Map<String, Object>> criarPlano(HttpServletRequest requisicao, @RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		var erros = new Erros();
		var corpo = Pydantic.corpoJson(requisicao, erros);
		var plano = corpo == null ? null : ModelosDaCobranca.lerPlano(corpo, erros);
		erros.lancarSeHouver();
		var p = Objects.requireNonNull(plano);
		planos.criarPlano(p.codigo(), p.nome(), p.mensal(), p.anual(), p.motivo(), quem(sessao));
		return json(HttpStatus.CREATED, Map.of("codigo", p.codigo(), "ativo", false));
	}

	@PatchMapping("/api/equipe/planos/{codigo}")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	@ComCorpoJson
	Map<String, Object> alterarPlano(@PathVariable("codigo") String codigo, HttpServletRequest requisicao, @RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		var erros = new Erros();
		var corpo = Pydantic.corpoJson(requisicao, erros);
		var alteracao = corpo == null ? null : ModelosDaCobranca.lerAlteracao(corpo, erros);
		erros.lancarSeHouver();
		var a = Objects.requireNonNull(alteracao);
		var quem = quem(sessao);
		var anual = planos.alterarPlano(codigo, a.nome(), a.ativo(), a.precoEnviado(), a.precoDoNumeroAdicional(), a.anualEnviado(), a.parcelas(),
				a.parcelaCentavos(), quem);
		if (anual != null) {
			// O filtro de auditoria grava a rota e o código; o que mudou no anual (antes, depois, motivo e quem) entra numa linha própria (spec X lote 4, X16).
			var alvo = new LinkedHashMap<String, Object>();
			alvo.put("codigo", codigo);
			alvo.put("anual_no_cartao_antes", anual.get("antes"));
			alvo.put("anual_no_cartao_depois", anual.get("depois"));
			alvo.put("motivo", a.motivo());
			alvo.put("alterado_por", quem.login());
			auditoria.registrar(sessao, "PATCH", ROTA_DO_ANUAL, JsonDoPythonLido.dumps(alvo, false), 200);
		}
		return Map.of("codigo", codigo);
	}

	@PostMapping("/api/equipe/planos/{codigo}/precos")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	@ComCorpoJson
	ResponseEntity<Map<String, Object>> novoPreco(@PathVariable("codigo") String codigo, HttpServletRequest requisicao,
			@RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		var erros = new Erros();
		var corpo = Pydantic.corpoJson(requisicao, erros);
		var preco = corpo == null ? null : ModelosDaCobranca.lerPreco(corpo, erros, relogio.getZone());
		erros.lancarSeHouver();
		var p = Objects.requireNonNull(preco);
		var saida = planos.novaVersao(codigo, p.periodicidade(), p.valorCentavos(), p.vigenteDesde(), p.soAData(), p.aplicacao(), p.dias(), p.motivo(),
				quem(sessao));
		return json(HttpStatus.CREATED, saida);
	}

	@GetMapping("/api/equipe/planos/{codigo}/assinaturas")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	List<Map<String, Object>> assinaturasDoPlano(@PathVariable("codigo") String codigo) {
		return planos.assinaturasDoPlano(codigo);
	}

	// --- a assinatura de um cliente ---

	@GetMapping(CLIENTE + "/cobranca")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	Map<String, Object> ficha(@PathVariable("id") String idBruto) {
		return cobranca.ficha(id(new Erros(), idBruto));
	}

	@PostMapping(CLIENTE + "/assinatura")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	@ComCorpoJson
	ResponseEntity<Map<String, Object>> criarAssinatura(@PathVariable("id") String idBruto, HttpServletRequest requisicao,
			@RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "id", idBruto, 1, Long.MAX_VALUE);
		var corpo = Pydantic.corpoJson(requisicao, erros);
		var nova = corpo == null ? null : ModelosDaCobranca.lerAssinatura(corpo, erros);
		erros.lancarSeHouver();
		var n = Objects.requireNonNull(nova);
		return json(HttpStatus.CREATED,
				cobranca.criarAssinatura(Objects.requireNonNull(id), n.plano(), n.periodicidade(), n.testeAte(), n.condicoes(), quem(sessao)));
	}

	/** Spec AS (DAS.6): troca a periodicidade de uma assinatura em teste que ainda não foi ligada no Asaas. */
	@PatchMapping(CLIENTE + "/assinatura")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	@ComCorpoJson
	Map<String, Object> trocarPeriodicidade(@PathVariable("id") String idBruto, HttpServletRequest requisicao,
			@RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "id", idBruto, 1, Long.MAX_VALUE);
		var corpo = Pydantic.corpoJson(requisicao, erros);
		String periodicidade = corpo == null ? null : ModelosDaCobranca.lerPeriodicidade(corpo, erros);
		erros.lancarSeHouver();
		return cobranca.trocarPeriodicidade(Objects.requireNonNull(id), Objects.requireNonNull(periodicidade), quem(sessao));
	}

	@PostMapping(CLIENTE + "/assinatura/condicoes")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	@ComCorpoJson
	ResponseEntity<Map<String, Object>> criarCondicao(@PathVariable("id") String idBruto, HttpServletRequest requisicao,
			@RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "id", idBruto, 1, Long.MAX_VALUE);
		var corpo = Pydantic.corpoJson(requisicao, erros);
		var condicao = corpo == null ? null : ModelosDaCobranca.lerCondicaoDoCorpo(corpo, erros);
		erros.lancarSeHouver();
		return json(HttpStatus.CREATED, cobranca.criarCondicao(Objects.requireNonNull(id), Objects.requireNonNull(condicao), quem(sessao)));
	}

	@PostMapping(CLIENTE + "/assinatura/condicoes/{cid}/encerrar")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	@ComCorpoJson
	Map<String, Object> encerrarCondicao(@PathVariable("id") String idBruto, @PathVariable("cid") String cidBruto, HttpServletRequest requisicao,
			@RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "id", idBruto, 1, Long.MAX_VALUE);
		Long cid = Pydantic.inteiroDoCaminho(erros, "cid", cidBruto, 1, Long.MAX_VALUE);
		var corpo = Pydantic.corpoJson(requisicao, erros);
		String motivo = corpo == null ? null : ModelosDaCobranca.lerMotivo(corpo, erros);
		erros.lancarSeHouver();
		cobranca.encerrarCondicao(Objects.requireNonNull(id), Objects.requireNonNull(cid), Objects.requireNonNull(motivo), quem(sessao));
		return Map.of("ok", true);
	}

	@PostMapping(CLIENTE + "/pagamentos/manual")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	@ComCorpoJson
	ResponseEntity<Map<String, Object>> baixaManual(@PathVariable("id") String idBruto, HttpServletRequest requisicao,
			@RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "id", idBruto, 1, Long.MAX_VALUE);
		var corpo = Pydantic.corpoJson(requisicao, erros);
		var baixa = corpo == null ? null : ModelosDaCobranca.lerBaixa(corpo, erros, relogio.getZone());
		erros.lancarSeHouver();
		var b = Objects.requireNonNull(baixa);
		return json(HttpStatus.CREATED,
				cobranca.baixaManual(Objects.requireNonNull(id), b.valorCentavos(), b.vencimento(), b.pagoEm(), b.motivo(), quem(sessao)));
	}

	@PostMapping(CLIENTE + "/assinatura/suspender")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	@ComCorpoJson
	Map<String, Object> suspender(@PathVariable("id") String idBruto, HttpServletRequest requisicao, @RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "id", idBruto, 1, Long.MAX_VALUE);
		var corpo = Pydantic.corpoJson(requisicao, erros);
		String motivo = corpo == null ? null : ModelosDaCobranca.lerMotivo(corpo, erros);
		erros.lancarSeHouver();
		return cobranca.suspender(Objects.requireNonNull(id), Objects.requireNonNull(motivo), quem(sessao));
	}

	@PostMapping(CLIENTE + "/assinatura/reativar")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	@ComCorpoJson
	Map<String, Object> reativar(@PathVariable("id") String idBruto, HttpServletRequest requisicao, @RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "id", idBruto, 1, Long.MAX_VALUE);
		var corpo = Pydantic.corpoJson(requisicao, erros);
		String motivo = corpo == null ? null : ModelosDaCobranca.lerMotivo(corpo, erros);
		erros.lancarSeHouver();
		return cobranca.reativar(Objects.requireNonNull(id), Objects.requireNonNull(motivo), quem(sessao));
	}

	@PostMapping(CLIENTE + "/assinatura/cancelar")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	@ComCorpoJson
	Map<String, Object> cancelar(@PathVariable("id") String idBruto, HttpServletRequest requisicao, @RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "id", idBruto, 1, Long.MAX_VALUE);
		var corpo = Pydantic.corpoJson(requisicao, erros);
		var quando = corpo == null ? null : ModelosDaCobranca.lerCancelamento(corpo, erros);
		erros.lancarSeHouver();
		var q = Objects.requireNonNull(quando);
		return cobranca.cancelar(Objects.requireNonNull(id), q.motivo(), q.agora(), quem(sessao));
	}

	@GetMapping("/api/equipe/cobranca/previa")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	List<Map<String, Object>> previa() {
		return cobranca.previa();
	}

	// --- o Asaas (A2) ---

	@PostMapping(CLIENTE + "/assinatura/asaas")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	@ComCorpoJson
	Map<String, Object> ligarNoAsaas(@PathVariable("id") String idBruto, HttpServletRequest requisicao, @RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "id", idBruto, 1, Long.MAX_VALUE);
		var corpo = Pydantic.corpoJson(requisicao, erros);
		String forma = corpo == null ? null : ModelosDaCobranca.lerForma(corpo, erros);
		erros.lancarSeHouver();
		var servico = ligacao.getIfAvailable();
		if (servico == null) {
			throw new ErroHttp(404, "Not Found");
		}
		return servico.ligar(Objects.requireNonNull(id), Objects.requireNonNull(forma), quem(sessao));
	}

	/** Spec AS (DAS.3): a equipe gera o link do cartão (checkout recorrente do Asaas) para mandar ao cliente; sem corpo. */
	@PostMapping(CLIENTE + "/assinatura/asaas/cartao")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	Map<String, Object> linkDoCartao(@PathVariable("id") String idBruto, @RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "id", idBruto, 1, Long.MAX_VALUE);
		erros.lancarSeHouver();
		var servico = checkout.getIfAvailable();
		if (servico == null) {
			throw new ErroHttp(404, "Not Found");
		}
		quem(sessao);
		var link = servico.gerar(Objects.requireNonNull(id));
		return Map.of("link", link.link(), "expira_em", link.expiraEm().toString());
	}

	@PostMapping(CLIENTE + "/assinatura/asaas/sincronizar")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	Map<String, Object> sincronizar(@PathVariable("id") String idBruto, @RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "id", idBruto, 1, Long.MAX_VALUE);
		erros.lancarSeHouver();
		var servico = sincronizacao.getIfAvailable();
		if (servico == null) {
			throw new ErroHttp(404, "Not Found");
		}
		quem(sessao);
		return servico.sincronizar(Objects.requireNonNull(id));
	}

	/**
	 * Spec X, lote 6 (DX20.3): a equipe marca ou tira a marca de "conta de teste" (fora dos dias de teste e dos totais; nunca desliga função). Motivo obrigatório; repetir o estado atual não grava
	 * histórico. Responde com a marca vigente.
	 */
	@PutMapping("/api/equipe/clientes/{id}/conta-de-teste")
	@SoNoAtendimento
	@ExigePermissao(funcao = CatalogoDePermissoes.EQUIPE)
	@ComCorpoJson
	Map<String, Object> marcarContaDeTeste(@PathVariable("id") String idBruto, HttpServletRequest requisicao,
			@RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		var erros = new Erros();
		long id = id(erros, idBruto);
		var corpoJson = Pydantic.corpoJson(requisicao, erros);
		var marcada = corpoJson == null ? null : ContaDeTesteMarcada.ler(corpoJson, erros);
		erros.lancarSeHouver();
		var lida = Objects.requireNonNull(marcada);
		var resultado = cobranca.definirContaDeTeste(id, lida.contaDeTeste(), lida.motivo(), quem(sessao));
		var saida = new LinkedHashMap<String, Object>();
		saida.put("conta_de_teste", resultado.contaDeTeste());
		saida.put("marca", resultado.marca().map(m -> {
			var marca = new LinkedHashMap<String, Object>();
			marca.put("marcada", m.marcada());
			marca.put("motivo", m.motivo());
			marca.put("em", m.em().toString());
			marca.put("por", m.por());
			return marca;
		}).orElse(null));
		return saida;
	}
}
