package br.com.confirmia.assistente.equipe;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import br.com.confirmia.assistente.base.equipe.cobranca.Cobranca;
import br.com.confirmia.assistente.base.equipe.cobranca.Cobranca.NovaCondicao;
import br.com.confirmia.assistente.base.equipe.cobranca.PrecosDosPlanos;
import br.com.confirmia.assistente.base.equipe.cobranca.ValorDaAssinatura;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import tools.jackson.databind.JsonNode;

/** Os corpos das rotas da cobrança da equipe (spec A): lidos com os mesmos erros {@code 422} das outras rotas, sem gravar nada se algum campo falha. */
final class ModelosDaCobranca {

	static final int MOTIVO_MINIMO = 3;
	static final int MOTIVO_MAXIMO = 500;
	private static final List<String> TIPOS = List.of(ValorDaAssinatura.PRECO_ESPECIAL, ValorDaAssinatura.DESCONTO_PERCENTUAL, ValorDaAssinatura.DESCONTO_VALOR,
			ValorDaAssinatura.TESTE_ESTENDIDO, ValorDaAssinatura.CORTESIA);

	private ModelosDaCobranca() {
	}

	/** O teto da parcela do anual no cartão (R$ 100.000,00): com 24 parcelas o total cabe folgado num long e ninguém digita um valor desses de propósito. */
	static final long PARCELA_MAXIMA_CENTAVOS = 10_000_000L;

	record Plano(String codigo, String nome, long mensal, long anual, String motivo) {
	}

	/**
	 * {@code precoEnviado}: o corpo trouxe {@code preco_numero_adicional_centavos} (nulo apaga o preço; spec O, O7). {@code anualEnviado}: trouxe {@code anual_no_cartao} (nulo apaga as
	 * duas colunas; spec X lote 4, X16: só cadastro, sem cobrança parcelada).
	 */
	record AlteracaoDoPlano(@Nullable String nome, @Nullable Boolean ativo, boolean precoEnviado, @Nullable Long precoDoNumeroAdicional, boolean anualEnviado,
			@Nullable Integer parcelas, @Nullable Long parcelaCentavos, String motivo) {
	}

	record NovoPreco(String periodicidade, long valorCentavos, @Nullable OffsetDateTime vigenteDesde, boolean soAData, String aplicacao, @Nullable Integer dias,
			String motivo) {
	}

	record NovaAssinatura(String plano, String periodicidade, LocalDate testeAte, List<Cobranca.NovaCondicao> condicoes) {
	}

	record Baixa(long valorCentavos, LocalDate vencimento, OffsetDateTime pagoEm, String motivo) {
	}

	record Quando(String motivo, boolean agora) {
	}

	private static @Nullable JsonNode raiz(JsonNode corpo, Erros erros, Set<String> campos) {
		var base = Pydantic.loc("body");
		JsonNode obj = Pydantic.objeto(erros, base, corpo);
		if (obj != null) {
			Pydantic.extraProibido(erros, base, obj, campos);
		}
		return obj;
	}

	private static @Nullable String motivo(JsonNode obj, Erros erros, List<Object> base) {
		if (!obj.has("motivo")) {
			Pydantic.faltando(erros, Pydantic.loc(base, "motivo"));
			return null;
		}
		return Pydantic.texto(erros, Pydantic.loc(base, "motivo"), obj.get("motivo"), true, MOTIVO_MINIMO, MOTIVO_MAXIMO, null);
	}

	private static @Nullable LocalDate data(JsonNode no, Erros erros, List<Object> loc) {
		String texto = Pydantic.texto(erros, loc, no, true, 10, 10, "^\\d{4}-\\d{2}-\\d{2}$");
		if (texto == null) {
			return null;
		}
		try {
			return LocalDate.parse(texto);
		}
		catch (DateTimeParseException invalida) {
			erros.adicionar(loc, "Input should be a valid date");
			return null;
		}
	}

	private static @Nullable Long centavos(JsonNode obj, String campo, Erros erros, List<Object> base) {
		if (!obj.has(campo)) {
			Pydantic.faltando(erros, Pydantic.loc(base, campo));
			return null;
		}
		return Pydantic.inteiro(erros, Pydantic.loc(base, campo), obj.get(campo), 1, Long.MAX_VALUE);
	}

	static @Nullable String lerMotivo(JsonNode corpo, Erros erros) {
		JsonNode obj = raiz(corpo, erros, Set.of("motivo"));
		return obj == null ? null : motivo(obj, erros, Pydantic.loc("body"));
	}

	static @Nullable Quando lerCancelamento(JsonNode corpo, Erros erros) {
		JsonNode obj = raiz(corpo, erros, Set.of("motivo", "quando"));
		if (obj == null) {
			return null;
		}
		var base = Pydantic.loc("body");
		String motivo = motivo(obj, erros, base);
		String quando = !obj.has("quando") ? "fim_do_periodo"
				: Pydantic.literal(erros, Pydantic.loc(base, "quando"), obj.get("quando"), List.of("agora", "fim_do_periodo"));
		return motivo == null || quando == null ? null : new Quando(motivo, "agora".equals(quando));
	}

	static @Nullable Plano lerPlano(JsonNode corpo, Erros erros) {
		JsonNode obj = raiz(corpo, erros, Set.of("codigo", "nome", "precos", "motivo"));
		if (obj == null) {
			return null;
		}
		var base = Pydantic.loc("body");
		String codigo = obj.has("codigo") ? Pydantic.texto(erros, Pydantic.loc(base, "codigo"), obj.get("codigo"), true, 3, 60, "^[a-z0-9][a-z0-9-]*$") : null;
		if (!obj.has("codigo")) {
			Pydantic.faltando(erros, Pydantic.loc(base, "codigo"));
		}
		String nome = obj.has("nome") ? Pydantic.texto(erros, Pydantic.loc(base, "nome"), obj.get("nome"), true, 1, 100, null) : null;
		if (!obj.has("nome")) {
			Pydantic.faltando(erros, Pydantic.loc(base, "nome"));
		}
		Long mensal = null;
		Long anual = null;
		if (!obj.has("precos")) {
			Pydantic.faltando(erros, Pydantic.loc(base, "precos"));
		}
		else {
			var basePrecos = Pydantic.loc(base, "precos");
			JsonNode precos = Pydantic.objeto(erros, basePrecos, obj.get("precos"));
			if (precos != null) {
				Pydantic.extraProibido(erros, basePrecos, precos, Set.of("mensal", "anual"));
				mensal = centavos(precos, "mensal", erros, basePrecos);
				anual = centavos(precos, "anual", erros, basePrecos);
			}
		}
		String motivo = motivo(obj, erros, base);
		return codigo == null || nome == null || mensal == null || anual == null || motivo == null ? null : new Plano(codigo, nome, mensal, anual, motivo);
	}

	static @Nullable AlteracaoDoPlano lerAlteracao(JsonNode corpo, Erros erros) {
		JsonNode obj = raiz(corpo, erros, Set.of("nome", "ativo", "preco_numero_adicional_centavos", "anual_no_cartao", "motivo"));
		if (obj == null) {
			return null;
		}
		var base = Pydantic.loc("body");
		boolean precoEnviado = obj.has("preco_numero_adicional_centavos");
		Long preco = precoEnviado && !obj.get("preco_numero_adicional_centavos").isNull()
				? Pydantic.inteiro(erros, Pydantic.loc(base, "preco_numero_adicional_centavos"), obj.get("preco_numero_adicional_centavos"), 0, Long.MAX_VALUE)
				: null;
		String nome = obj.has("nome") ? Pydantic.texto(erros, Pydantic.loc(base, "nome"), obj.get("nome"), true, 1, 100, null) : null;
		Boolean ativo = obj.has("ativo") ? Pydantic.booleano(erros, Pydantic.loc(base, "ativo"), obj.get("ativo")) : null;
		boolean anualEnviado = obj.has("anual_no_cartao");
		Integer parcelas = null;
		Long parcelaCentavos = null;
		if (anualEnviado && !obj.get("anual_no_cartao").isNull()) {
			var baseAnual = Pydantic.loc(base, "anual_no_cartao");
			JsonNode anual = Pydantic.objeto(erros, baseAnual, obj.get("anual_no_cartao"));
			if (anual != null) {
				Pydantic.extraProibido(erros, baseAnual, anual, Set.of("parcelas", "parcela_centavos"));
				if (anual.has("parcelas")) {
					Long lidas = Pydantic.inteiro(erros, Pydantic.loc(baseAnual, "parcelas"), anual.get("parcelas"), 2, 24);
					parcelas = lidas == null ? null : lidas.intValue();
				}
				else {
					Pydantic.faltando(erros, Pydantic.loc(baseAnual, "parcelas"));
				}
				if (anual.has("parcela_centavos")) {
					parcelaCentavos = Pydantic.inteiro(erros, Pydantic.loc(baseAnual, "parcela_centavos"), anual.get("parcela_centavos"), 1,
							PARCELA_MAXIMA_CENTAVOS);
				}
				else {
					Pydantic.faltando(erros, Pydantic.loc(baseAnual, "parcela_centavos"));
				}
			}
		}
		if (!obj.has("nome") && !obj.has("ativo") && !precoEnviado && !anualEnviado) {
			erros.adicionar(base, "Informe nome, ativo, preco_numero_adicional_centavos ou anual_no_cartao");
		}
		String motivo = motivo(obj, erros, base);
		return motivo == null ? null : new AlteracaoDoPlano(nome, ativo, precoEnviado, preco, anualEnviado, parcelas, parcelaCentavos, motivo);
	}

	static @Nullable NovoPreco lerPreco(JsonNode corpo, Erros erros, ZoneId zona) {
		JsonNode obj = raiz(corpo, erros, Set.of("periodicidade", "valor_centavos", "vigente_desde", "aplicacao", "dias_para_existentes", "motivo"));
		if (obj == null) {
			return null;
		}
		var base = Pydantic.loc("body");
		String periodicidade = !obj.has("periodicidade") ? null
				: Pydantic.literal(erros, Pydantic.loc(base, "periodicidade"), obj.get("periodicidade"), List.of("mensal", "anual"));
		if (!obj.has("periodicidade")) {
			Pydantic.faltando(erros, Pydantic.loc(base, "periodicidade"));
		}
		Long valor = centavos(obj, "valor_centavos", erros, base);
		OffsetDateTime desde = null;
		boolean soAData = false;
		if (obj.has("vigente_desde") && !obj.get("vigente_desde").isNull()) {
			var loc = Pydantic.loc(base, "vigente_desde");
			String texto = Pydantic.texto(erros, loc, obj.get("vigente_desde"), true, 10, 40, null);
			if (texto != null) {
				try {
					if (texto.length() == 10) {
						desde = LocalDate.parse(texto).atStartOfDay(zona).toOffsetDateTime();
						soAData = true;
					}
					else {
						desde = OffsetDateTime.parse(texto);
					}
				}
				catch (DateTimeParseException invalida) {
					erros.adicionar(loc, "Input should be a valid datetime");
				}
			}
		}
		String aplicacao = !obj.has("aplicacao") ? null
				: Pydantic.literal(erros, Pydantic.loc(base, "aplicacao"), obj.get("aplicacao"), PrecosDosPlanos.APLICACOES);
		if (!obj.has("aplicacao")) {
			Pydantic.faltando(erros, Pydantic.loc(base, "aplicacao"));
		}
		Integer dias = null;
		boolean temDias = obj.has("dias_para_existentes") && !obj.get("dias_para_existentes").isNull();
		if (temDias) {
			Long lido = Pydantic.inteiro(erros, Pydantic.loc(base, "dias_para_existentes"), obj.get("dias_para_existentes"), 1, 365);
			dias = lido == null ? null : Math.toIntExact(lido);
		}
		if ("todas_em_dias".equals(aplicacao) && !temDias) {
			Pydantic.faltando(erros, Pydantic.loc(base, "dias_para_existentes"));
		}
		else if (aplicacao != null && !"todas_em_dias".equals(aplicacao) && temDias) {
			erros.adicionar(Pydantic.loc(base, "dias_para_existentes"), "Só vale em todas_em_dias");
		}
		String motivo = motivo(obj, erros, base);
		if (periodicidade == null || valor == null || aplicacao == null || motivo == null || ("todas_em_dias".equals(aplicacao) && dias == null)) {
			return null;
		}
		return new NovoPreco(periodicidade, valor, desde, soAData, aplicacao, dias, motivo);
	}

	static @Nullable NovaCondicao lerCondicao(JsonNode corpo, Erros erros, List<Object> base) {
		JsonNode obj = Pydantic.objeto(erros, base, corpo);
		if (obj == null) {
			return null;
		}
		Pydantic.extraProibido(erros, base, obj, Set.of("tipo", "valor", "inicio", "fim", "motivo"));
		String tipo = !obj.has("tipo") ? null : Pydantic.literal(erros, Pydantic.loc(base, "tipo"), obj.get("tipo"), TIPOS);
		if (!obj.has("tipo")) {
			Pydantic.faltando(erros, Pydantic.loc(base, "tipo"));
		}
		Long valor = null;
		if (obj.has("valor") && !obj.get("valor").isNull()) {
			valor = Pydantic.inteiro(erros, Pydantic.loc(base, "valor"), obj.get("valor"), 1, Long.MAX_VALUE);
		}
		LocalDate inicio = obj.has("inicio") && !obj.get("inicio").isNull() ? data(obj.get("inicio"), erros, Pydantic.loc(base, "inicio")) : null;
		boolean fimInformado = obj.has("fim");
		LocalDate fim = fimInformado && !obj.get("fim").isNull() ? data(obj.get("fim"), erros, Pydantic.loc(base, "fim")) : null;
		String motivo = motivo(obj, erros, base);
		return tipo == null || motivo == null || (obj.has("valor") && !obj.get("valor").isNull() && valor == null) ? null
				: new Cobranca.NovaCondicao(tipo, valor, inicio, fimInformado, fim, motivo);
	}

	static @Nullable NovaCondicao lerCondicaoDoCorpo(JsonNode corpo, Erros erros) {
		return lerCondicao(corpo, erros, Pydantic.loc("body"));
	}

	/** As periodicidades de uma assinatura: as do preço e o anual em parcelas no cartão (spec AS, DAS.4). */
	static final List<String> PERIODICIDADES_DA_ASSINATURA = List.of("mensal", "anual", "anual_parcelado");

	/** O corpo de {@code PATCH .../assinatura}: só {@code periodicidade} (spec AS, DAS.6). */
	static @Nullable String lerPeriodicidade(JsonNode corpo, Erros erros) {
		JsonNode obj = raiz(corpo, erros, Set.of("periodicidade"));
		if (obj == null) {
			return null;
		}
		var base = Pydantic.loc("body");
		if (!obj.has("periodicidade")) {
			Pydantic.faltando(erros, Pydantic.loc(base, "periodicidade"));
			return null;
		}
		return Pydantic.literal(erros, Pydantic.loc(base, "periodicidade"), obj.get("periodicidade"), PERIODICIDADES_DA_ASSINATURA);
	}

	static @Nullable NovaAssinatura lerAssinatura(JsonNode corpo, Erros erros) {
		JsonNode obj = raiz(corpo, erros, Set.of("plano", "periodicidade", "teste_ate", "condicoes"));
		if (obj == null) {
			return null;
		}
		var base = Pydantic.loc("body");
		String plano = obj.has("plano") ? Pydantic.texto(erros, Pydantic.loc(base, "plano"), obj.get("plano"), true, 1, 60, null) : null;
		if (!obj.has("plano")) {
			Pydantic.faltando(erros, Pydantic.loc(base, "plano"));
		}
		String periodicidade = !obj.has("periodicidade") ? null
				: Pydantic.literal(erros, Pydantic.loc(base, "periodicidade"), obj.get("periodicidade"), PERIODICIDADES_DA_ASSINATURA);
		if (!obj.has("periodicidade")) {
			Pydantic.faltando(erros, Pydantic.loc(base, "periodicidade"));
		}
		LocalDate teste = obj.has("teste_ate") ? data(obj.get("teste_ate"), erros, Pydantic.loc(base, "teste_ate")) : null;
		if (!obj.has("teste_ate")) {
			Pydantic.faltando(erros, Pydantic.loc(base, "teste_ate"));
		}
		var condicoes = new ArrayList<Cobranca.NovaCondicao>();
		boolean condicoesOk = true;
		if (obj.has("condicoes") && !obj.get("condicoes").isNull()) {
			JsonNode lista = obj.get("condicoes");
			if (!lista.isArray()) {
				erros.adicionar(Pydantic.loc(base, "condicoes"), "Input should be a valid list");
				condicoesOk = false;
			}
			else {
				int i = 0;
				for (JsonNode item : lista) {
					var lida = lerCondicao(item, erros, Pydantic.loc(Pydantic.loc(base, "condicoes"), i++));
					if (lida == null) {
						condicoesOk = false;
					}
					else {
						condicoes.add(lida);
					}
				}
			}
		}
		return plano == null || periodicidade == null || teste == null || !condicoesOk ? null : new NovaAssinatura(plano, periodicidade, teste, condicoes);
	}

	static @Nullable Baixa lerBaixa(JsonNode corpo, Erros erros, ZoneId zona) {
		JsonNode obj = raiz(corpo, erros, Set.of("valor_centavos", "vencimento", "pago_em", "motivo"));
		if (obj == null) {
			return null;
		}
		var base = Pydantic.loc("body");
		Long valor = centavos(obj, "valor_centavos", erros, base);
		LocalDate vencimento = obj.has("vencimento") ? data(obj.get("vencimento"), erros, Pydantic.loc(base, "vencimento")) : null;
		if (!obj.has("vencimento")) {
			Pydantic.faltando(erros, Pydantic.loc(base, "vencimento"));
		}
		OffsetDateTime pagoEm = null;
		if (!obj.has("pago_em")) {
			Pydantic.faltando(erros, Pydantic.loc(base, "pago_em"));
		}
		else {
			var loc = Pydantic.loc(base, "pago_em");
			String texto = Pydantic.texto(erros, loc, obj.get("pago_em"), true, 10, 40, null);
			if (texto != null) {
				try {
					pagoEm = texto.length() == 10 ? LocalDate.parse(texto).atStartOfDay(zona).toOffsetDateTime() : OffsetDateTime.parse(texto);
				}
				catch (DateTimeParseException invalida) {
					erros.adicionar(loc, "Input should be a valid datetime");
				}
			}
		}
		String motivo = motivo(obj, erros, base);
		return valor == null || vencimento == null || pagoEm == null || motivo == null ? null : new Baixa(valor, vencimento, pagoEm, motivo);
	}

	static @Nullable String lerForma(JsonNode corpo, Erros erros) {
		JsonNode obj = raiz(corpo, erros, Set.of("forma"));
		if (obj == null) {
			return null;
		}
		var base = Pydantic.loc("body");
		if (!obj.has("forma")) {
			Pydantic.faltando(erros, Pydantic.loc(base, "forma"));
			return null;
		}
		return Pydantic.literal(erros, Pydantic.loc(base, "forma"), obj.get("forma"), List.of("cartao", "boleto"));
	}
}
