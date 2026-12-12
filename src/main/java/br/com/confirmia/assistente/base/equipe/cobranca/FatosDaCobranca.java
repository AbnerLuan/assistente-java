package br.com.confirmia.assistente.base.equipe.cobranca;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import org.jspecify.annotations.Nullable;

import br.com.confirmia.assistente.base.equipe.cobranca.ValorDaAssinatura.Condicao;
import tools.jackson.databind.JsonNode;

/**
 * Os fatos de uma assinatura, lidos de {@code equipe.fatos_da_cobranca} (V29): a assinatura, as cobranças e as condições, e a conta que o estado e o valor precisam, sem SQL e sem relógio.
 * A mesma leitura serve à equipe (na camada) e ao cliente (a própria cobrança); o motivo interno nunca está nela.
 */
public record FatosDaCobranca(Assinatura assinatura, List<Pagamento> pagamentos, List<Condicao> condicoes, ZoneId zona) {

	/**
	 * A assinatura; os valores das duas versões de preço vêm junto ({@code null} na assinatura antiga da F4, sem versão). {@code contaDeTeste}: a equipe marcou a conta como teste (X20): o estado
	 * fica em teste e nada vence.
	 */
	public record Assinatura(long id, long clienteId, String planoCodigo, String planoNome, String periodicidade, String estado,
			@Nullable OffsetDateTime testeAte,
			@Nullable String suspensaPor, @Nullable LocalDate cancelarEm, @Nullable OffsetDateTime canceladaEm, @Nullable Long precoId,
			@Nullable Long reajustePrecoId,
			@Nullable LocalDate reajusteEm, @Nullable String asaasAssinaturaId, @Nullable String forma, @Nullable Long valorNoAsaasCentavos,
			@Nullable OffsetDateTime cartaoConfirmadoEm, @Nullable Long precoValor, @Nullable Long reajusteValor, boolean contaDeTeste) {
	}

	/** Uma cobrança. */
	public record Pagamento(long id, LocalDate vencimento, long valorCentavos, String forma, String estado, @Nullable OffsetDateTime pagoEm,
			@Nullable String linkFatura,
			@Nullable String asaasCobrancaId, @Nullable String asaasAssinaturaId) {
	}

	/** Lê o jsonb; vazio se o cliente não tem assinatura (ou a função não respondeu). */
	public static @Nullable FatosDaCobranca ler(@Nullable JsonNode json, ZoneId zona) {
		if (json == null || json.isNull() || !json.has("assinatura")) {
			return null;
		}
		JsonNode a = json.get("assinatura");
		var assinatura = new Assinatura(a.get("id").asLong(), a.get("cliente_id").asLong(), exigir(a, "plano_codigo"), exigir(a, "plano_nome"),
				exigir(a, "periodicidade"),
				exigir(a, "estado"), instante(a, "teste_ate"), texto(a, "suspensa_por"), data(a, "cancelar_em"), instante(a, "cancelada_em"),
				longo(a, "preco_id"),
				longo(a, "reajuste_preco_id"), data(a, "reajuste_em"), texto(a, "asaas_assinatura_id"), texto(a, "forma"), longo(a, "valor_no_asaas_centavos"),
				instante(a, "cartao_confirmado_em"), longo(a, "preco_valor_centavos"), longo(a, "reajuste_valor_centavos"),
				a.has("conta_de_teste") && a.get("conta_de_teste").asBoolean(false));
		var pagamentos = new ArrayList<Pagamento>();
		for (JsonNode g : json.get("pagamentos")) {
			pagamentos.add(new Pagamento(g.get("id").asLong(), dataObrigatoria(g, "vencimento"), g.get("valor_centavos").asLong(), exigir(g, "forma"),
					exigir(g, "estado"),
					instante(g, "pago_em"), texto(g, "link_fatura"), texto(g, "asaas_cobranca_id"), texto(g, "asaas_assinatura_id")));
		}
		var condicoes = new ArrayList<Condicao>();
		for (JsonNode c : json.get("condicoes")) {
			OffsetDateTime encerrada = instante(c, "encerrada_em");
			condicoes.add(new Condicao(c.get("id").asLong(), exigir(c, "tipo"), longo(c, "valor"), dataObrigatoria(c, "inicio"), data(c, "fim"),
					encerrada == null ? null : encerrada.atZoneSameInstant(zona).toLocalDate()));
		}
		return new FatosDaCobranca(assinatura, List.copyOf(pagamentos), List.copyOf(condicoes), zona);
	}

	private static @Nullable String texto(JsonNode no, String campo) {
		JsonNode v = no.get(campo);
		return v == null || v.isNull() ? null : v.asString();
	}

	private static String exigir(JsonNode no, String campo) {
		return java.util.Objects.requireNonNull(texto(no, campo), campo);
	}

	private static LocalDate dataObrigatoria(JsonNode no, String campo) {
		return java.util.Objects.requireNonNull(data(no, campo), campo);
	}

	private static @Nullable Long longo(JsonNode no, String campo) {
		JsonNode v = no.get(campo);
		return v == null || v.isNull() ? null : v.asLong();
	}

	private static @Nullable LocalDate data(JsonNode no, String campo) {
		String v = texto(no, campo);
		return v == null ? null : LocalDate.parse(v);
	}

	private static @Nullable OffsetDateTime instante(JsonNode no, String campo) {
		String v = texto(no, campo);
		return v == null ? null : OffsetDateTime.parse(v);
	}

	/** O último dia do teste da própria assinatura ({@code teste_ate}, no fuso da instalação), ou nulo. */
	public @Nullable LocalDate testeAte() {
		return assinatura.testeAte() == null ? null : assinatura.testeAte().atZoneSameInstant(zona).toLocalDate();
	}

	/** O maior entre o {@code teste_ate} e o fim de um teste estendido vigente em {@code hoje}. */
	public @Nullable LocalDate fimDoTeste(LocalDate hoje) {
		LocalDate fim = testeAte();
		for (Condicao c : condicoes) {
			if (ValorDaAssinatura.TESTE_ESTENDIDO.equals(c.tipo()) && c.valeEm(hoje) && c.fim() != null && (fim == null || c.fim().isAfter(fim))) {
				fim = c.fim();
			}
		}
		return fim;
	}

	public boolean cortesiaVigente(LocalDate hoje) {
		return condicoes.stream().anyMatch(c -> ValorDaAssinatura.CORTESIA.equals(c.tipo()) && c.valeEm(hoje));
	}

	/**
	 * O último dia sem cobrança: o maior entre o {@code teste_ate} e o fim efetivo de cada teste estendido e cortesia já iniciados (o fim, ou o dia em que foram encerradas, o que vier
	 * primeiro). Cortesia sem prazo e sem encerramento não entra: enquanto vigente, nada atrasa.
	 */
	public @Nullable LocalDate ultimoDiaGratis(LocalDate hoje) {
		LocalDate ultimo = testeAte();
		for (Condicao c : condicoes) {
			boolean gratis = ValorDaAssinatura.TESTE_ESTENDIDO.equals(c.tipo()) || ValorDaAssinatura.CORTESIA.equals(c.tipo());
			if (!gratis || c.inicio().isAfter(hoje)) {
				continue;
			}
			LocalDate fim = c.fim();
			if (c.encerradaEm() != null && (fim == null || c.encerradaEm().isBefore(fim))) {
				fim = c.encerradaEm();
			}
			if (fim != null && (ultimo == null || fim.isAfter(ultimo))) {
				ultimo = fim;
			}
		}
		return ultimo;
	}

	/** A entrada do cálculo do estado (D2). */
	public EstadoDaAssinatura.Entrada entrada(LocalDate hoje) {
		var parcelas = pagamentos.stream().map(p -> new EstadoDaAssinatura.Parcela(p.estado(), p.vencimento())).toList();
		return new EstadoDaAssinatura.Entrada("cancelada".equals(assinatura.estado()), assinatura.cancelarEm(), "equipe".equals(assinatura.suspensaPor()),
				fimDoTeste(hoje),
				cortesiaVigente(hoje), ultimoDiaGratis(hoje), parcelas, assinatura.contaDeTeste());
	}

	/** O preço da versão de um vencimento: a do reajuste se ele é {@code >= reajuste_em}, senão a da assinatura (D15). Vazio na assinatura sem versão. */
	public @Nullable Long precoDoVencimento(LocalDate vencimento) {
		Assinatura a = assinatura;
		if (a.reajusteEm() != null && a.reajusteValor() != null && !vencimento.isBefore(a.reajusteEm())) {
			return a.reajusteValor();
		}
		return a.precoValor();
	}

	/** O valor de um vencimento pela D15b; vazio se a assinatura não tem versão de preço. */
	public @Nullable Long valorDoVencimento(LocalDate vencimento) {
		Long preco = precoDoVencimento(vencimento);
		return preco == null ? null : ValorDaAssinatura.calcular(preco, condicoes, vencimento);
	}

	/** O próximo vencimento: a cobrança pendente mais próxima; sem cobrança, o fim do período grátis (D14); senão o último vencimento mais um ciclo. */
	public LocalDate proximoVencimento(LocalDate hoje) {
		FatosDaCobranca f = this;
		LocalDate pendente = null;
		LocalDate ultimo = null;
		for (var p : f.pagamentos()) {
			if ("cancelado".equals(p.estado())) {
				continue;
			}
			if (("pendente".equals(p.estado()) || "atrasado".equals(p.estado())) && !p.vencimento().isBefore(hoje)
					&& (pendente == null || p.vencimento().isBefore(pendente))) {
				pendente = p.vencimento();
			}
			if (ultimo == null || p.vencimento().isAfter(ultimo)) {
				ultimo = p.vencimento();
			}
		}
		if (pendente != null) {
			return pendente;
		}
		LocalDate candidato;
		if (ultimo == null) {
			LocalDate gratis = f.ultimoDiaGratis(hoje);
			candidato = gratis == null ? hoje : gratis;
		}
		else {
			candidato = "anual".equals(f.assinatura().periodicidade()) ? ultimo.plusYears(1) : ultimo.plusMonths(1);
		}
		return candidato.isBefore(hoje) ? hoje : candidato;
	}

	/** O valor do vencimento sem contar a cortesia (a primeira cobrança de quem tem cortesia por prazo é a do dia em que ela acaba). */
	public @Nullable Long valorDoVencimentoSemCortesia(LocalDate vencimento) {
		Long preco = precoDoVencimento(vencimento);
		var sem = condicoes.stream().filter(c -> !ValorDaAssinatura.CORTESIA.equals(c.tipo())).toList();
		return preco == null ? null : ValorDaAssinatura.calcular(preco, sem, vencimento);
	}
}
