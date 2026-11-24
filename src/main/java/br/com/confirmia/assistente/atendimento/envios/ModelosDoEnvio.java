package br.com.confirmia.assistente.atendimento.envios;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;

import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import tools.jackson.databind.JsonNode;

/**
 * Os corpos do envio em massa (rotas_envio.py: PreviaIn e LoteIn), validados como o pydantic v2: um erro por campo, na ordem do modelo,
 * e o {@code extra_forbidden} por último, sem eco do valor. Campo constrangido recusa surrogate solto com {@code string_unicode} (D16 da 14).
 */
final class ModelosDoEnvio {

	static final int LIMITE_CHAVE = 128;
	static final int LIMITE_NOME = 200;
	static final int LIMITE_TEXTO = 16384;
	static final int LIMITE_JANELA = 5;
	private static final Set<String> CAMPOS_DA_PREVIA = Set.of("numero_id", "numeros", "intervalo_min_s", "intervalo_max_s");
	private static final Set<String> CAMPOS_DO_LOTE = Set.of("chave", "numero_id", "nome", "texto", "numeros", "intervalo_min_s",
			"intervalo_max_s", "janela_inicio", "janela_fim", "aceite");

	private ModelosDoEnvio() {
	}

	/** Os inteiros do intervalo chegam como Long (ou BigInteger se passarem de 64 bits): quem decide é o {@link EnvioEmMassa}. */
	record PreviaIn(long numeroId, List<String> numeros, Object intervaloMinS, Object intervaloMaxS) {
	}

	record LoteIn(String chave, long numeroId, String nome, String texto, List<String> numeros, Object intervaloMinS,
			Object intervaloMaxS, String janelaInicio, String janelaFim, boolean aceite) {
	}

	private static JsonNode objeto(JsonNode corpo, Erros erros) {
		return corpo == null ? null : Pydantic.objeto(erros, Pydantic.loc("body"), corpo);
	}

	private static String texto(Erros erros, List<Object> loc, JsonNode no, int maximo) {
		if (Pydantic.surrogateSolto(erros, loc, no)) {
			return null;
		}
		return Pydantic.texto(erros, loc, no, false, null, maximo, null);
	}

	/** O {@code Id} (1..2^63-1, lax como o int do pydantic). */
	private static Long id(Erros erros, JsonNode obj, String campo) {
		var loc = Pydantic.loc("body", campo);
		JsonNode no = obj.get(campo);
		if (no == null) {
			Pydantic.faltando(erros, loc, obj);
			return null;
		}
		return Pydantic.inteiro(erros, loc, no, 1, Long.MAX_VALUE);
	}

	/** {@code list[Annotated[str, max_length=40]]} com no máximo 2000 itens (conferido depois dos itens). */
	private static List<String> numeros(Erros erros, JsonNode obj) {
		var loc = Pydantic.loc("body", "numeros");
		JsonNode no = obj.get("numeros");
		if (no == null) {
			Pydantic.faltando(erros, loc, obj);
			return null;
		}
		if (!no.isArray()) {
			erros.adicionar("list_type", loc, "Input should be a valid list", no);
			return null;
		}
		int antes = erros.tamanho();
		var itens = new ArrayList<String>();
		int i = 0;
		for (JsonNode item : no) {
			itens.add(texto(erros, Pydantic.loc(loc, i), item, EnvioEmMassa.MAX_TAMANHO_DO_VALOR));
			i++;
		}
		if (erros.tamanho() == antes && itens.size() > EnvioEmMassa.MAX_VALORES_RECEBIDOS) {
			var ctx = new LinkedHashMap<String, Object>();
			ctx.put("field_type", "List");
			ctx.put("max_length", EnvioEmMassa.MAX_VALORES_RECEBIDOS);
			ctx.put("actual_length", itens.size());
			erros.adicionar("too_long", loc,
					"List should have at most " + EnvioEmMassa.MAX_VALORES_RECEBIDOS + " items after validation, not " + itens.size(), no,
					ctx);
		}
		return itens;
	}

	/** {@code StrictInt}: só inteiro do JSON (nada de texto, real nem booleano). */
	private static Object inteiroEstrito(Erros erros, List<Object> loc, JsonNode no) {
		if (no == null || !no.isIntegralNumber()) {
			erros.adicionar("int_type", loc, "Input should be a valid integer", no);
			return null;
		}
		BigInteger valor = no.bigIntegerValue();
		return valor.bitLength() < 64 ? (Object) valor.longValue() : valor;
	}

	private static Object intervalo(Erros erros, JsonNode obj, String campo, Object padrao) {
		var loc = Pydantic.loc("body", campo);
		JsonNode no = obj.get(campo);
		if (no == null) {
			if (padrao == null) {
				Pydantic.faltando(erros, loc, obj);
			}
			return padrao;
		}
		return inteiroEstrito(erros, loc, no);
	}

	static PreviaIn lerPreviaIn(JsonNode corpo, Erros erros) {
		JsonNode obj = objeto(corpo, erros);
		if (obj == null) {
			return null;
		}
		int antes = erros.tamanho();
		Long numeroId = id(erros, obj, "numero_id");
		List<String> numeros = numeros(erros, obj);
		Object minimo = intervalo(erros, obj, "intervalo_min_s", (long) EnvioEmMassa.INTERVALO_MIN_PADRAO);
		Object maximo = intervalo(erros, obj, "intervalo_max_s", (long) EnvioEmMassa.INTERVALO_MAX_PADRAO);
		Pydantic.extraProibido(erros, Pydantic.loc("body"), obj, CAMPOS_DA_PREVIA);
		return erros.tamanho() > antes ? null : new PreviaIn(numeroId, numeros, minimo, maximo);
	}

	private static String textoObrigatorio(Erros erros, JsonNode obj, String campo, int maximo) {
		var loc = Pydantic.loc("body", campo);
		JsonNode no = obj.get(campo);
		if (no == null) {
			Pydantic.faltando(erros, loc, obj);
			return null;
		}
		return texto(erros, loc, no, maximo);
	}

	static LoteIn lerLoteIn(JsonNode corpo, Erros erros) {
		JsonNode obj = objeto(corpo, erros);
		if (obj == null) {
			return null;
		}
		int antes = erros.tamanho();
		String chave = textoObrigatorio(erros, obj, "chave", LIMITE_CHAVE);
		Long numeroId = id(erros, obj, "numero_id");
		String nome = null;
		JsonNode no = obj.get("nome");
		if (no != null && !no.isNull()) {
			nome = texto(erros, Pydantic.loc("body", "nome"), no, LIMITE_NOME);
		}
		String texto = textoObrigatorio(erros, obj, "texto", LIMITE_TEXTO);
		List<String> numeros = numeros(erros, obj);
		Object minimo = intervalo(erros, obj, "intervalo_min_s", null);
		Object maximo = intervalo(erros, obj, "intervalo_max_s", null);
		String inicio = textoObrigatorio(erros, obj, "janela_inicio", LIMITE_JANELA);
		String fim = textoObrigatorio(erros, obj, "janela_fim", LIMITE_JANELA);
		boolean aceite = false;
		var locAceite = Pydantic.loc("body", "aceite");
		no = obj.get("aceite");
		if (no == null) {
			Pydantic.faltando(erros, locAceite, obj);
		}
		else if (no.isBoolean()) {
			aceite = no.booleanValue();
		}
		else {
			erros.adicionar("bool_type", locAceite, "Input should be a valid boolean", no);
		}
		Pydantic.extraProibido(erros, Pydantic.loc("body"), obj, CAMPOS_DO_LOTE);
		return erros.tamanho() > antes ? null
				: new LoteIn(chave, numeroId, nome, texto, numeros, minimo, maximo, inicio, fim, aceite);
	}
}
