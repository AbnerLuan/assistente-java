package br.com.confirmia.assistente.base.equipe.cobranca;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import br.com.confirmia.assistente.base.cliente.ClienteDaInstalacao;
import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.IdDoCliente;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.equipe.AuditoriaDoAcesso;
import br.com.confirmia.assistente.base.equipe.cobranca.EstadoDaAssinatura.Estado;
import br.com.confirmia.assistente.base.equipe.cobranca.ValorDaAssinatura.Condicao;
import br.com.confirmia.assistente.base.erro.ErroDeCampo;
import br.com.confirmia.assistente.base.erro.ErroDeValidacao;
import br.com.confirmia.assistente.base.erro.ErroHttp;

/**
 * Os casos de uso da cobrança (spec A, A1): criar a assinatura, condição comercial e cortesia, baixa manual, suspender, reativar, cancelar e recalcular. Cada um roda <b>numa transação
 * só</b>, na camada da equipe, com a assinatura travada ({@code SELECT ... FOR UPDATE}); o estado é sempre recalculado dos fatos ({@link EstadoDaAssinatura}) e a mudança de
 * {@code cliente.situacao} acontece na mesma transação (D3). Duas ações ao mesmo tempo na mesma assinatura: uma ganha, a outra recalcula sobre o resultado. Depois do commit, a ação da
 * equipe vira linha na auditoria do cliente (o caminho explícito {@code entrarNoCliente}, fora da transação), e a transição ruim vira aviso à equipe. Cliente sem assinatura nunca é tocado.
 */
@Component
@NoPerfilAtendimento
public class Cobranca {

	private static final Logger LOG = LoggerFactory.getLogger("assistente");
	/** A rota-modelo gravada na auditoria do cliente. */
	public static final String ROTA_DA_ASSINATURA = "/api/equipe/clientes/{id}/assinatura";

	/** Quem da equipe agiu. */
	public record Quem(long membroId, String login) {
	}

	/** Uma condição pedida. {@code fimInformado} separa "sem fim informado" de "fim nulo" (sem prazo). */
	public record NovaCondicao(String tipo, @Nullable Long valor, @Nullable LocalDate inicio, boolean fimInformado, @Nullable LocalDate fim, String motivo) {
	}

	/** O que o recálculo decidiu. */
	public record Mudanca(long assinaturaId, long clienteId, String de, String para, int diasDeAtraso, long eventoId) {

		public boolean mudou() {
			return !de.equals(para);
		}
	}

	private final RepositorioDaCobranca repositorio;
	private final TransactionTemplate transacao;
	private final Clock relogio;
	private final ConfigDaCobranca config;
	private final AvisosDaCobranca avisos;
	private final AuditoriaDoAcesso auditoria;
	private final ClienteDaInstalacao instalacao;
	private final ObjectProvider<DoAsaas> doAsaas;

	Cobranca(RepositorioDaCobranca repositorio, TransactionTemplate transacao, Clock relogio, ConfigDaCobranca config, AvisosDaCobranca avisos,
			AuditoriaDoAcesso auditoria,
			ClienteDaInstalacao instalacao, ObjectProvider<DoAsaas> doAsaas) {
		this.repositorio = repositorio;
		this.transacao = transacao;
		this.relogio = relogio;
		this.config = config;
		this.avisos = avisos;
		this.auditoria = auditoria;
		this.instalacao = instalacao;
		this.doAsaas = doAsaas;
	}

	public LocalDate hoje() {
		return LocalDate.now(relogio);
	}

	/** Roda na camada da equipe, numa transação. */
	public <T> T naTransacao(Supplier<T> corpo) {
		return ContextoDoCliente.naCamadaDaEquipe(() -> transacao.execute(status -> corpo.get()));
	}

	// --- a leitura da equipe ---

	/** A tela "Cobrança" do cliente (D21): a assinatura, as condições, as cobranças e os eventos. {@code 404} se o cliente não existe; sem assinatura, {@code assinatura: null}. */
	public Map<String, Object> ficha(long clienteId) {
		return ContextoDoCliente.naCamadaDaEquipe(() -> {
			if (repositorio.situacaoDoCliente(clienteId).isEmpty()) {
				throw new ErroHttp(404, "Cliente não encontrado");
			}
			var saida = new LinkedHashMap<String, Object>();
			FatosDaCobranca f = repositorio.fatos(clienteId);
			if (f == null) {
				saida.put("assinatura", null);
				saida.put("condicoes", List.of());
				saida.put("pagamentos", List.of());
				saida.put("eventos", List.of());
				saida.put("cortesias_no_mes", cortesiasNoMes());
				return saida;
			}
			LocalDate hoje = hoje();
			var r = EstadoDaAssinatura.calcular(f.entrada(hoje), hoje, config.regras());
			var a = f.assinatura();
			var assinatura = new LinkedHashMap<String, Object>();
			assinatura.put("id", a.id());
			assinatura.put("estado", a.estado());
			assinatura.put("estado_calculado", r.estado().valor());
			assinatura.put("conta_de_teste", a.contaDeTeste());
			assinatura.put("plano", a.planoCodigo());
			assinatura.put("plano_nome", a.planoNome());
			assinatura.put("periodicidade", a.periodicidade());
			LocalDate fimDoTeste = f.fimDoTeste(hoje);
			assinatura.put("teste_ate", fimDoTeste == null ? null : fimDoTeste.toString());
			assinatura.put("suspensa_por", a.suspensaPor());
			assinatura.put("cancelar_em", a.cancelarEm() == null ? null : a.cancelarEm().toString());
			assinatura.put("dias_de_atraso", r.diasDeAtraso());
			assinatura.put("cortesia", f.cortesiaVigente(hoje));
			assinatura.put("preco_id", a.precoId());
			assinatura.put("reajuste_preco_id", a.reajustePrecoId());
			assinatura.put("reajuste_em", a.reajusteEm() == null ? null : a.reajusteEm().toString());
			assinatura.put("ligada_no_asaas", a.asaasAssinaturaId() != null || a.parcelamentoId() != null);
			assinatura.put("anual_parcelas", a.anualParcelas());
			assinatura.put("anual_parcela_centavos", a.anualParcelaCentavos());
			LocalDate fimDoPeriodo = f.fimDoPeriodoParcelado();
			assinatura.put("fim_do_periodo", fimDoPeriodo == null ? null : fimDoPeriodo.toString());
			assinatura.put("renovacao_em", fimDoPeriodo == null ? null : fimDoPeriodo.minusDays(DIAS_DO_AVISO_DE_RENOVACAO).toString());
			assinatura.put("forma", a.forma());
			assinatura.put("cartao_confirmado", a.cartaoConfirmadoEm() != null);
			assinatura.put("valor_hoje_centavos", f.valorDoVencimento(hoje));
			LocalDate proximo = proximoVencimento(f, hoje);
			assinatura.put("proximo_vencimento", proximo.toString());
			assinatura.put("valor_proximo_vencimento_centavos", f.valorDoVencimento(proximo));
			saida.put("assinatura", assinatura);
			saida.put("condicoes", repositorio.condicoesDaEquipe(a.id()));
			saida.put("pagamentos", repositorio.pagamentosDaEquipe(a.id()));
			saida.put("eventos", repositorio.eventos(a.id()));
			saida.put("cortesias_no_mes", cortesiasNoMes());
			return saida;
		});
	}

	/** A prévia da régua (D5): as assinaturas cujo estado calculado hoje difere do gravado. Só lê. */
	public List<Map<String, Object>> previa() {
		return ContextoDoCliente.naCamadaDaEquipe(() -> {
			var lista = new ArrayList<Map<String, Object>>();
			LocalDate hoje = hoje();
			for (long id : repositorio.assinaturasDaRegua()) {
				repositorio.clienteDaAssinatura(id).map(repositorio::fatos).ifPresent(f -> {
					var r = EstadoDaAssinatura.calcular(f.entrada(hoje), hoje, config.regras());
					if (!r.estado().valor().equals(f.assinatura().estado())) {
						var linha = new LinkedHashMap<String, Object>();
						linha.put("cliente_id", f.assinatura().clienteId());
						linha.put("assinatura_id", f.assinatura().id());
						linha.put("de", f.assinatura().estado());
						linha.put("para", r.estado().valor());
						linha.put("dias_de_atraso", r.diasDeAtraso());
						lista.add(linha);
					}
				});
			}
			return lista;
		});
	}

	private int cortesiasNoMes() {
		YearMonth mes = YearMonth.from(hoje());
		var zona = relogio.getZone();
		return repositorio.cortesiasCriadas(mes.atDay(1).atStartOfDay(zona).toOffsetDateTime(),
				mes.plusMonths(1).atDay(1).atStartOfDay(zona).toOffsetDateTime());
	}

	/**
	 * O cartão está confirmado pelo Asaas (um pagamento no cartão confirmado) ou há cortesia vigente (spec A, A4, CAA.25): o que a aprovação do cadastro exige quando a chave
	 * {@code assistente.cobranca.cartao-na-ativacao} está ligada. Cliente sem assinatura não está. Só dentro da camada da equipe.
	 */
	public boolean cartaoOuCortesia(long clienteId) {
		FatosDaCobranca f = repositorio.fatos(clienteId);
		return f != null && !"cancelada".equals(f.assinatura().estado()) && (f.assinatura().cartaoConfirmadoEm() != null || f.cortesiaVigente(hoje()));
	}

	/** O próximo vencimento ({@link FatosDaCobranca#proximoVencimento}). */
	public LocalDate proximoVencimento(FatosDaCobranca f, LocalDate hoje) {
		return f.proximoVencimento(hoje);
	}

	// --- criar a assinatura e as condições ---

	/** Cria a assinatura de um cliente existente (CAA.2): em {@code teste} até {@code testeAte}, na versão vigente do preço, com as condições iniciais. */
	public Map<String, Object> criarAssinatura(long clienteId, String codigoDoPlano, String periodicidade, LocalDate testeAte, List<NovaCondicao> iniciais,
			Quem quem) {
		var resposta = naTransacao(() -> criarNaTransacao(clienteId, codigoDoPlano, periodicidade, testeAte, iniciais, quem, "assinatura criada"));
		depois(resposta.getKey(), quem, "POST", ROTA_DA_ASSINATURA);
		return resposta.getValue();
	}

	/** Quantos dias antes do fim do período do anual parcelado a equipe recebe o aviso de renovação (spec AS, DAS.5). */
	public static final int DIAS_DO_AVISO_DE_RENOVACAO = 35;

	/** Os dias do teste que a aprovação do cadastro dá (spec B, D3): o teste vai até o 30º dia contando o de hoje (a W3 mostra "dia X de 30"). */
	public static final int DIAS_DO_TESTE_NA_APROVACAO = 30;

	/**
	 * A aprovação do cadastro com a assinatura em teste (spec B, CAB.2 a CAB.5): {@code aprovar} e a criação da assinatura (o mesmo caminho de {@link #criarAssinatura}, mensal, teste de
	 * {@value #DIAS_DO_TESTE_NA_APROVACAO} dias) rodam <b>numa transação só</b>: se uma falha, a outra desfaz. Cliente que já tem assinatura viva não ganha outra (o plano ainda é conferido).
	 * Plano inexistente, inativo ou sem preço vigente vira 422 com {@code loc ["body", "plano"]}. Devolve {@code true} se criou a assinatura.
	 */
	public boolean aprovarComAssinatura(long clienteId, String codigoDoPlano, Quem quem, Runnable aprovar) {
		Map.Entry<Mudanca, Map<String, Object>> resposta;
		try {
			resposta = naTransacao(() -> {
				var plano = repositorio.plano(codigoDoPlano).orElseThrow(() -> new ErroHttp(422, "plano_inexistente"));
				if (!plano.ativo()) {
					throw new ErroHttp(422, "plano_inativo");
				}
				if (repositorio.precoVigente(plano.id(), "mensal", OffsetDateTime.now(relogio)).isEmpty()) {
					throw new ErroHttp(422, "plano_sem_preco");
				}
				aprovar.run();
				FatosDaCobranca viva = repositorio.fatos(clienteId);
				if (viva != null && !"cancelada".equals(viva.assinatura().estado())) {
					return null;
				}
				return criarNaTransacao(clienteId, codigoDoPlano, "mensal", hoje().plusDays(DIAS_DO_TESTE_NA_APROVACAO - 1L), List.of(), quem,
						"assinatura criada na aprovação do cadastro");
			});
		}
		catch (ErroHttp recusa) {
			String motivo = recusa.getMessage();
			if (recusa.status() == 422 && motivo != null && List.of("plano_inexistente", "plano_inativo", "plano_sem_preco").contains(motivo)) {
				throw new ErroDeValidacao(List.of(new ErroDeCampo(List.of("body", "plano"), motivo)));
			}
			throw recusa;
		}
		if (resposta == null) {
			return false;
		}
		depois(resposta.getKey(), quem, "POST", ROTA_DA_ASSINATURA);
		return true;
	}

	/** O miolo de criar a assinatura: dentro da transação da equipe; quem chama cuida do {@link #depois}. */
	private Map.Entry<Mudanca, Map<String, Object>> criarNaTransacao(long clienteId, String codigoDoPlano, String periodicidade, LocalDate testeAte,
			List<NovaCondicao> iniciais, Quem quem, String motivo) {
		String situacao = repositorio.situacaoDoCliente(clienteId).orElseThrow(() -> new ErroHttp(404, "Cliente não encontrado"));
		if (clienteId == instalacao.id().valor()) {
			throw new ErroHttp(422, "cliente_da_instalacao");
		}
		if ("encerrado".equals(situacao)) {
			throw new ErroHttp(422, "cliente_encerrado");
		}
		var plano = repositorio.plano(codigoDoPlano).orElseThrow(() -> new ErroHttp(422, "plano_inexistente"));
		if (!plano.ativo()) {
			throw new ErroHttp(422, "plano_inativo");
		}
		LocalDate hoje = hoje();
		if (testeAte.isBefore(hoje)) {
			throw new ErroHttp(422, "teste_no_passado");
		}
		var existente = repositorio.travarDoCliente(clienteId);
		if (existente.isPresent()) {
			FatosDaCobranca antiga = repositorio.fatos(clienteId);
			if (antiga != null && !"cancelada".equals(antiga.assinatura().estado())) {
				throw new ErroHttp(409, "assinatura_existente");
			}
		}
		var versao = versaoDoPreco(plano.id(), periodicidade);
		long id;
		try {
			id = repositorio.inserirAssinatura(clienteId, plano.id(), periodicidade, testeAte.atStartOfDay(relogio.getZone()).toOffsetDateTime(), versao.id());
		}
		catch (DuplicateKeyException corrida) {
			throw new ErroHttp(409, "assinatura_existente");
		}
		for (NovaCondicao c : iniciais) {
			inserirCondicao(Objects.requireNonNull(repositorio.fatos(clienteId)), c, quem);
		}
		Mudanca m = recalcular(id, "equipe", quem, motivo);
		repositorio.registrarEvento(id, clienteId, "criacao", "nenhuma", m.para(), "equipe", motivo + " no plano " + plano.codigo(), quem.membroId());
		var saida = new LinkedHashMap<String, Object>();
		saida.put("assinatura_id", id);
		saida.put("estado", m.para());
		saida.put("preco_id", versao.id());
		return Map.entry(m, (Map<String, Object>) saida);
	}

	/**
	 * A versão de preço que a assinatura guarda: a da periodicidade, e a anual para o anual parcelado (spec AS, DAS.4: o preço do plano é mensal ou anual, o parcelamento vem do plano).
	 * Plano sem parcelamento não aceita o anual parcelado ({@code 422 plano_sem_parcelado}).
	 */
	private RepositorioDaCobranca.Versao versaoDoPreco(long planoId, String periodicidade) {
		String doPreco = periodicidade;
		if (FatosDaCobranca.ANUAL_PARCELADO.equals(periodicidade)) {
			if (repositorio.parcelamentoDoPlano(planoId).isEmpty()) {
				throw new ErroHttp(422, "plano_sem_parcelado");
			}
			doPreco = "anual";
		}
		return repositorio.precoVigente(planoId, doPreco, OffsetDateTime.now(relogio)).orElseThrow(() -> new ErroHttp(422, "plano_sem_preco"));
	}

	/**
	 * Troca a periodicidade de uma assinatura em teste que ainda não foi ligada no Asaas (spec AS, DAS.6): {@code 409 ja_ligada} (assinatura, parcelamento ou checkout vigente no Asaas),
	 * {@code 409 fora_do_teste}, {@code 409 ligacao_em_curso}, {@code 422 plano_sem_parcelado} / {@code plano_sem_preco}. A versão de preço passa à da nova periodicidade e um reajuste pendente (da antiga) sai.
	 */
	/** Quanto tempo a marca de ligação ({@code ligando_desde}) vale: depois disso um processo que caiu não trava para sempre. */
	public static final java.time.Duration JANELA_DA_LIGACAO = java.time.Duration.ofMinutes(2);

	public Map<String, Object> trocarPeriodicidade(long clienteId, String periodicidade, Quem quem) {
		var resposta = naTransacao(() -> {
			long id = repositorio.travarDoCliente(clienteId).orElseThrow(() -> new ErroHttp(404, "O cliente não tem assinatura"));
			FatosDaCobranca f = Objects.requireNonNull(repositorio.fatos(clienteId));
			var a = f.assinatura();
			if ("cancelada".equals(a.estado())) {
				throw new ErroHttp(409, "assinatura_cancelada");
			}
			if (a.asaasAssinaturaId() != null || a.parcelamentoId() != null || repositorio.checkoutVigente(id, OffsetDateTime.now(relogio))) {
				throw new ErroHttp(409, "ja_ligada");
			}
			// A marca da ligação/criação do checkout é gravada sob este mesmo lock: com ela viva, trocar deixaria o Asaas com ciclo e valor diferentes dos locais
			if (repositorio.ligacaoEmCurso(id, OffsetDateTime.now(relogio), JANELA_DA_LIGACAO)) {
				throw new ErroHttp(409, "ligacao_em_curso");
			}
			if (!"teste".equals(a.estado())) {
				throw new ErroHttp(409, "fora_do_teste");
			}
			var plano = repositorio.planoDaAssinatura(id).orElseThrow(() -> new ErroHttp(422, "plano_inexistente"));
			var versao = versaoDoPreco(plano.id(), periodicidade);
			if (!periodicidade.equals(a.periodicidade())) {
				repositorio.trocarPeriodicidade(id, periodicidade, versao.id());
			}
			Mudanca m = recalcular(id, "equipe", quem, "periodicidade " + periodicidade);
			repositorio.registrarEvento(id, clienteId, "periodicidade", m.para(), m.para(), "equipe",
					"periodicidade de " + a.periodicidade() + " para " + periodicidade, quem.membroId());
			var saida = new LinkedHashMap<String, Object>();
			saida.put("periodicidade", periodicidade);
			saida.put("preco_id", versao.id());
			saida.put("estado", m.para());
			return Map.entry(m, (Map<String, Object>) saida);
		});
		depois(resposta.getKey(), quem, "PATCH", ROTA_DA_ASSINATURA);
		return resposta.getValue();
	}

	/** Cria uma condição comercial ou a cortesia (CAA.7, CAA.33). */
	public Map<String, Object> criarCondicao(long clienteId, NovaCondicao nova, Quem quem) {
		var resposta = naTransacao(() -> {
			long id = repositorio.travarDoCliente(clienteId).orElseThrow(() -> new ErroHttp(404, "O cliente não tem assinatura"));
			FatosDaCobranca f = Objects.requireNonNull(repositorio.fatos(clienteId));
			if ("cancelada".equals(f.assinatura().estado())) {
				throw new ErroHttp(409, "assinatura_cancelada");
			}
			long condicaoId = inserirCondicao(f, nova, quem);
			Mudanca m = recalcular(id, "equipe", quem, "condição " + nova.tipo());
			repositorio.registrarEvento(id, clienteId, "condicao", m.para(), m.para(), "equipe", "condição " + nova.tipo() + " criada: " + nova.motivo(),
					quem.membroId());
			FatosDaCobranca depois = Objects.requireNonNull(repositorio.fatos(clienteId));
			var condicao = new LinkedHashMap<String, Object>();
			condicao.put("id", condicaoId);
			condicao.put("tipo", nova.tipo());
			condicao.put("valor", nova.valor());
			var vigente = depois.condicoes().stream().filter(c -> c.id() == condicaoId).findFirst().orElseThrow();
			condicao.put("inicio", vigente.inicio().toString());
			condicao.put("fim", vigente.fim() == null ? null : vigente.fim().toString());
			var saida = new LinkedHashMap<String, Object>();
			saida.put("condicao", condicao);
			saida.put("valor_proximo_vencimento", depois.valorDoVencimento(proximoVencimento(depois, hoje())));
			saida.put("cortesias_no_mes", cortesiasNoMes());
			return Map.entry(m, (Map<String, Object>) saida);
		});
		depois(resposta.getKey(), quem, "POST", ROTA_DA_ASSINATURA + "/condicoes");
		conferirValorNoAsaas(resposta.getKey().assinaturaId());
		return resposta.getValue();
	}

	/** Encerra a condição sem apagá-la (CAA.33); recalcula na hora (CAA.7). */
	public void encerrarCondicao(long clienteId, long condicaoId, String motivo, Quem quem) {
		var m = naTransacao(() -> {
			long id = repositorio.travarDoCliente(clienteId).orElseThrow(() -> new ErroHttp(404, "O cliente não tem assinatura"));
			if (!repositorio.condicaoExiste(condicaoId, clienteId)) {
				throw new ErroHttp(404, "Condição não encontrada");
			}
			if (!repositorio.encerrarCondicao(condicaoId, clienteId, motivo, quem.membroId())) {
				throw new ErroHttp(409, "condicao_ja_encerrada");
			}
			Mudanca mudanca = recalcular(id, "equipe", quem, "condição encerrada");
			repositorio.registrarEvento(id, clienteId, "condicao_encerrada", mudanca.para(), mudanca.para(), "equipe",
					"condição " + condicaoId + " encerrada: " + motivo,
					quem.membroId());
			return mudanca;
		});
		depois(m, quem, "POST", ROTA_DA_ASSINATURA + "/condicoes/{cid}/encerrar");
		conferirValorNoAsaas(m.assinaturaId());
	}

	/** O que um desconto, um preço especial, um teste estendido e a cortesia exigem; a conta de valor confere que o desconto não zera o preço (D15b). Devolve o id. */
	private long inserirCondicao(FatosDaCobranca f, NovaCondicao nova, Quem quem) {
		LocalDate hoje = hoje();
		String tipo = nova.tipo();
		Long valor = nova.valor();
		boolean comValor = ValorDaAssinatura.PRECO_ESPECIAL.equals(tipo) || ValorDaAssinatura.DESCONTO_VALOR.equals(tipo)
				|| ValorDaAssinatura.DESCONTO_PERCENTUAL.equals(tipo);
		if (comValor != (valor != null) || (valor != null && valor <= 0)
				|| (ValorDaAssinatura.DESCONTO_PERCENTUAL.equals(tipo) && valor != null && valor > 9999)) {
			throw new ErroHttp(422, "valor_da_condicao");
		}
		LocalDate inicio = nova.inicio() == null ? hoje : nova.inicio();
		LocalDate fim = nova.fim();
		if (!nova.fimInformado() && ValorDaAssinatura.CORTESIA.equals(tipo)) {
			// O padrão da cortesia é o fim do teste (D8); com o teste já vencido, a equipe precisa dizer o fim (ou null, sem prazo)
			LocalDate fimDoTeste = f.fimDoTeste(hoje);
			if (fimDoTeste == null || fimDoTeste.isBefore(inicio)) {
				throw new ErroHttp(422, "fim_obrigatorio");
			}
			fim = fimDoTeste;
		}
		if (ValorDaAssinatura.TESTE_ESTENDIDO.equals(tipo) && fim == null) {
			throw new ErroHttp(422, "fim_obrigatorio");
		}
		if (fim != null && fim.isBefore(inicio)) {
			throw new ErroHttp(422, "fim_antes_do_inicio");
		}
		var novaCondicao = new Condicao(0, tipo, valor, inicio, fim, null);
		for (Condicao c : f.condicoes()) {
			if (!c.encerrada() && c.grupo().equals(novaCondicao.grupo()) && sobrepoe(c, novaCondicao)) {
				throw new ErroHttp(409, "condicao_sobreposta");
			}
		}
		Long preco = f.precoDoVencimento(inicio.isBefore(hoje) ? hoje : inicio);
		if (preco != null) {
			var todas = new ArrayList<>(f.condicoes());
			todas.add(novaCondicao);
			try {
				ValorDaAssinatura.calcular(preco, todas, inicio.isBefore(hoje) ? hoje : inicio);
			}
			catch (IllegalArgumentException zera) {
				throw new ErroHttp(422, "desconto_zera_o_valor");
			}
		}
		return repositorio.inserirCondicao(f.assinatura().id(), f.assinatura().clienteId(), tipo, valor, inicio, fim, nova.motivo(), quem.membroId());
	}

	private static boolean sobrepoe(Condicao a, Condicao b) {
		boolean aAcabaAntes = a.fim() != null && a.fim().isBefore(b.inicio());
		boolean bAcabaAntes = b.fim() != null && b.fim().isBefore(a.inicio());
		return !aAcabaAntes && !bAcabaAntes;
	}

	// --- baixa manual, suspender, reativar, cancelar ---

	/** A baixa manual (Pix direto, CAA.6 e CAA.8): quita a cobrança em aberto do vencimento ou grava uma nova, paga, com motivo e membro. */
	public Map<String, Object> baixaManual(long clienteId, long valorCentavos, LocalDate vencimento, OffsetDateTime pagoEm, String motivo, Quem quem) {
		var resposta = naTransacao(() -> {
			long id = repositorio.travarDoCliente(clienteId).orElseThrow(() -> new ErroHttp(404, "O cliente não tem assinatura"));
			String antes = Objects.requireNonNull(repositorio.fatos(clienteId)).assinatura().estado();
			long pagamento = repositorio.pagamentoEmAberto(id, vencimento).map(existente -> {
				repositorio.quitarManualmente(existente, valorCentavos, pagoEm, motivo, quem.membroId());
				return existente;
			}).orElseGet(() -> repositorio.inserirBaixaManual(id, clienteId, valorCentavos, vencimento, pagoEm, motivo, quem.membroId()));
			Mudanca m = recalcular(id, "equipe", quem, "baixa manual");
			repositorio.registrarEvento(id, clienteId, "baixa_manual", antes, m.para(), "equipe", "baixa manual do vencimento " + vencimento + ": " + motivo,
					quem.membroId());
			var saida = new LinkedHashMap<String, Object>();
			saida.put("pagamento_id", pagamento);
			saida.put("estado", m.para());
			return Map.entry(m, (Map<String, Object>) saida);
		});
		Mudanca m = resposta.getKey();
		depois(m, quem, "POST", "/api/equipe/clientes/{id}/pagamentos/manual");
		if ("cancelada".equals(m.para())) {
			avisos.aEquipe("baixa-cancelada:" + m.assinaturaId() + ":" + vencimento,
					"Deu Retorno: pagamento de assinatura cancelada (cliente " + clienteId + ")",
					"Pagamento de assinatura cancelada", "Baixa manual registrada na assinatura cancelada " + m.assinaturaId() + " (cliente " + clienteId
							+ "). O estado continua cancelado: decida se cria uma assinatura nova.");
		}
		return resposta.getValue();
	}

	public Map<String, Object> suspender(long clienteId, String motivo, Quem quem) {
		return acaoDeEstado(clienteId, quem, "suspensao", motivo, "/api/equipe/clientes/{id}/assinatura/suspender", (id, f) -> {
			// Suspensa pela régua vira suspensa pela equipe (só a equipe a reativa); já suspensa pela equipe ou cancelada: 409
			if ("cancelada".equals(f.assinatura().estado()) || ("suspensa".equals(f.assinatura().estado()) && "equipe".equals(f.assinatura().suspensaPor()))) {
				throw new ErroHttp(409, "estado_nao_permite");
			}
			repositorio.marcarSuspensaPor(id, "equipe");
		});
	}

	public Map<String, Object> reativar(long clienteId, String motivo, Quem quem) {
		return acaoDeEstado(clienteId, quem, "reativacao", motivo, "/api/equipe/clientes/{id}/assinatura/reativar", (id, f) -> {
			if (!"suspensa".equals(f.assinatura().estado()) || !"equipe".equals(f.assinatura().suspensaPor())) {
				throw new ErroHttp(409, "estado_nao_permite");
			}
			repositorio.marcarSuspensaPor(id, null);
		});
	}

	/** Cancela {@code agora} ou no {@code fim_do_periodo} (a data do próximo vencimento, gravada em {@code cancelar_em}; até lá o serviço segue). */
	public Map<String, Object> cancelar(long clienteId, String motivo, boolean agora, Quem quem) {
		var resultado = acaoDeEstado(clienteId, quem, "cancelamento", motivo, "/api/equipe/clientes/{id}/assinatura/cancelar", (id, f) -> {
			if ("cancelada".equals(f.assinatura().estado())) {
				throw new ErroHttp(409, "estado_nao_permite");
			}
			LocalDate quando = agora ? hoje() : proximoVencimento(f, hoje());
			repositorio.agendarCancelamento(id, quando, motivo);
		});
		var comData = new LinkedHashMap<>(resultado);
		FatosDaCobranca f = ContextoDoCliente.naCamadaDaEquipe(() -> repositorio.fatos(clienteId));
		if (!agora && f != null) {
			// DAS.8: o cancelamento no fim do período cancela no Asaas na hora, para ele não gerar a cobrança do dia do vencimento; a assinatura daqui segue viva até a data
			DoAsaas asaas = doAsaas.getIfAvailable();
			if (asaas != null) {
				asaas.cancelarPendente(f.assinatura().id());
			}
		}
		comData.put("cancelar_em", f == null || f.assinatura().cancelarEm() == null ? null : f.assinatura().cancelarEm().toString());
		return comData;
	}

	private interface Preparo {

		void aplicar(long assinaturaId, FatosDaCobranca fatos);
	}

	private Map<String, Object> acaoDeEstado(long clienteId, Quem quem, String acao, String motivo, String rota, Preparo preparo) {
		var resposta = naTransacao(() -> {
			long id = repositorio.travarDoCliente(clienteId).orElseThrow(() -> new ErroHttp(404, "O cliente não tem assinatura"));
			FatosDaCobranca f = Objects.requireNonNull(repositorio.fatos(clienteId));
			preparo.aplicar(id, f);
			Mudanca m = recalcular(id, "equipe", quem, motivo);
			repositorio.registrarEvento(id, clienteId, acao, f.assinatura().estado(), m.para(), "equipe", motivo, quem.membroId());
			var saida = new LinkedHashMap<String, Object>();
			saida.put("estado", m.para());
			return Map.entry(m, (Map<String, Object>) saida);
		});
		depois(resposta.getKey(), quem, "POST", rota);
		return resposta.getValue();
	}

	// --- a conta de teste (spec X, lote 6, X20) ---

	/** O resultado de marcar ou desmarcar: se mudou alguma coisa e a marca vigente (a última linha do histórico). */
	public record ContaDeTeste(boolean contaDeTeste, boolean mudou, java.util.Optional<RepositorioDaCobranca.MarcaDaConta> marca) {
	}

	/**
	 * Marca ou desmarca a conta como teste: grava a marca, a linha do histórico (só se mudou; repetir não grava) e recalcula a assinatura na mesma transação, para uma conta que a régua
	 * já suspendeu por atraso voltar a {@code teste} e ao cliente {@code ativo} na hora. {@code 404} se o cliente não tem ativação. Nunca mexe em função (número, IA, agenda): só no estado
	 * calculado.
	 */
	public ContaDeTeste definirContaDeTeste(long clienteId, boolean valor, String motivo, Quem quem) {
		var resposta = naTransacao(() -> {
			boolean atual = repositorio.contaDeTeste(clienteId).orElseThrow(() -> new ErroHttp(404, "Cliente não encontrado"));
			if (atual == valor) {
				return Map.entry(java.util.Optional.<Mudanca>empty(), new ContaDeTeste(valor, false, repositorio.ultimaMarca(clienteId)));
			}
			repositorio.gravarContaDeTeste(clienteId, valor);
			repositorio.registrarMarcaDaConta(clienteId, valor, motivo, quem.membroId());
			var mudanca = repositorio.travarDoCliente(clienteId)
					.map(id -> recalcular(id, "equipe", quem, valor ? "conta marcada como teste" : "marca de conta de teste retirada"));
			return Map.entry(mudanca, new ContaDeTeste(valor, true, repositorio.ultimaMarca(clienteId)));
		});
		// Sem a auditoria do cliente (quem = null): o cliente lê a dele e não pode saber da marca; o aviso da transição ruim, se houver, sai como automático
		resposta.getKey().ifPresent(m -> depois(m, null, "PUT", ROTA_DA_MARCA));
		return resposta.getValue();
	}

	private static final String ROTA_DA_MARCA = "/api/equipe/clientes/{id}/conta-de-teste";

	// --- o recálculo (D2) ---

	/**
	 * Recalcula a assinatura dos fatos e grava só se mudou. Exige a camada da equipe aberta, uma transação e a assinatura já travada ({@link RepositorioDaCobranca#travar}). A mudança de
	 * situação do cliente (D3) e o evento vão na mesma transação. Quem chama cuida do que vem depois do commit ({@link #depois}).
	 */
	public Mudanca recalcular(long assinaturaId, String origem, @Nullable Quem quem, @Nullable String motivo) {
		long clienteId = repositorio.clienteDaAssinatura(assinaturaId).orElseThrow();
		FatosDaCobranca f = Objects.requireNonNull(repositorio.fatos(clienteId), "assinatura sem fatos");
		if (f.assinatura().id() != assinaturaId) {
			// A viva do cliente é outra (esta já foi cancelada e há uma nova): a antiga não se recalcula
			return new Mudanca(assinaturaId, clienteId, f.assinatura().estado(), f.assinatura().estado(), 0, 0);
		}
		LocalDate hoje = hoje();
		var resultado = EstadoDaAssinatura.calcular(f.entrada(hoje), hoje, config.regras());
		String atual = f.assinatura().estado();
		String novo = resultado.estado().valor();
		String suspensaPor = resultado.estado() == Estado.SUSPENSA ? ("equipe".equals(f.assinatura().suspensaPor()) ? "equipe" : "regua") : null;
		repositorio.espelharCortesia(assinaturaId, f.cortesiaVigente(hoje));
		long evento = 0;
		if (!atual.equals(novo)) {
			boolean passouACancelada = resultado.estado() == Estado.CANCELADA;
			repositorio.gravarApuracao(assinaturaId, novo, suspensaPor, f.cortesiaVigente(hoje), passouACancelada ? OffsetDateTime.now(relogio) : null,
					passouACancelada ? "atraso de " + resultado.diasDeAtraso() + " dias" : null,
					passouACancelada && f.assinatura().asaasAssinaturaId() != null);
			boolean suspensoAntes = suspenso(atual);
			boolean suspensoDepois = suspenso(novo);
			if (!suspensoAntes && suspensoDepois) {
				repositorio.mudarSituacao(clienteId, "ativo", "suspenso");
			}
			else if (suspensoAntes && !suspensoDepois) {
				repositorio.mudarSituacao(clienteId, "suspenso", "ativo");
			}
			evento = repositorio.registrarEvento(assinaturaId, clienteId, "estado", atual, novo, origem,
					motivo != null ? motivo : motivoAutomatico(resultado.diasDeAtraso(), origem),
					quem == null ? null : quem.membroId());
			LOG.info("Assinatura {} (cliente {}): {} -> {} ({})", assinaturaId, clienteId, atual, novo, origem);
		}
		else if (!Objects.equals(suspensaPor, f.assinatura().suspensaPor())) {
			repositorio.marcarSuspensaPor(assinaturaId, suspensaPor);
		}
		return new Mudanca(assinaturaId, clienteId, atual, novo, resultado.diasDeAtraso(), evento);
	}

	private static boolean suspenso(String estado) {
		return "suspensa".equals(estado) || "cancelada".equals(estado);
	}

	private static String motivoAutomatico(int atraso, String origem) {
		return atraso > 0 ? "atraso de " + atraso + " dias" : "recalculado (" + origem + ")";
	}

	/** A régua efetiva o reajuste de preço cujo dia chegou (D15), antes do recálculo; exige a mesma transação e a assinatura travada. Devolve se efetivou. */
	public boolean efetivarReajuste(long assinaturaId) {
		var motivo = repositorio.efetivarReajuste(assinaturaId, hoje());
		if (motivo.isEmpty()) {
			return false;
		}
		long clienteId = repositorio.clienteDaAssinatura(assinaturaId).orElseThrow();
		String estado = Objects.requireNonNull(repositorio.fatos(clienteId)).assinatura().estado();
		repositorio.registrarEvento(assinaturaId, clienteId, "reajuste", estado, estado, "equipe", motivo.get(), null);
		return true;
	}

	/** O que vem depois do commit: a linha na auditoria do cliente (ação da equipe), o aviso da transição ruim e o cancelamento pendente no Asaas. Nunca lança. */
	public void depois(Mudanca m, @Nullable Quem quem, String metodo, String rota) {
		if (quem != null) {
			try {
				ContextoDoCliente.naCamadaDaEquipe(() -> ContextoDoCliente.entrarNoCliente(new IdDoCliente(m.clienteId()), () -> {
					auditoria.registrar(quem.login(), metodo, rota, "{\"assinatura_id\": " + m.assinaturaId() + "}", 200);
					return null;
				}));
			}
			catch (RuntimeException semAuditoria) {
				LOG.error("A auditoria da ação na assinatura {} do cliente {} não foi gravada: {}", m.assinaturaId(), m.clienteId(),
						semAuditoria.getClass().getSimpleName());
			}
		}
		if (m.mudou()) {
			avisos.transicaoRuim(m.assinaturaId(), m.clienteId(), m.de(), m.para(), quem == null ? "automático" : "equipe", m.eventoId());
			if ("cancelada".equals(m.para())) {
				DoAsaas asaas = doAsaas.getIfAvailable();
				if (asaas != null) {
					asaas.cancelarPendente(m.assinaturaId());
				}
			}
		}
	}

	private void conferirValorNoAsaas(long assinaturaId) {
		DoAsaas asaas = doAsaas.getIfAvailable();
		if (asaas != null) {
			asaas.conferirValor(assinaturaId);
		}
	}
}
