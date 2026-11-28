package br.com.confirmia.assistente.atendimento.painel;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.json.JsonDoPythonLido;
import br.com.confirmia.assistente.base.erro.Pydantic;
import org.jspecify.annotations.Nullable;

import tools.jackson.databind.JsonNode;

/**
 * Os corpos do painel do atendimento (rotas.py: EstadoIn, MensagemIn, ConfigIn e BloqueioIn), validados como o pydantic v2:
 * um erro por campo, na ordem do modelo (e o {@code extra_forbidden} do ConfigIn por último). Campo constrangido recusa
 * surrogate solto com {@code string_unicode} (D16).
 */
final class ModelosDoPainel {

	static final int LIMITE_TEXTO_RECEBIDO = 40000;
	static final int LIMITE_CHAVE_RECEBIDA = 128;
	static final int LIMITE_MOTIVO = 200;
	static final int LIMITE_IA_INSTRUCOES = 4000;
	static final int LIMITE_IA_BASE = 30000;
	static final String PADRAO_GRUPO = "^[0-9]+(-[0-9]+)?@g\\.us$";
	static final List<String> ESTADOS = List.of("ia", "humano", "silenciada");
	static final List<String> MODOS = List.of("desligado", "sombra", "ia_primeiro", "humano_primeiro", "so_fora_do_horario");
	static final List<String> PAPEIS = List.of("atendimento", "comandos");

	private ModelosDoPainel() {
	}

	record MensagemIn(String chave, String texto) {
	}

	record BloqueioIn(String jid, String motivo) {
	}

	/** Só o que veio no corpo, na ordem dos campos do modelo (o {@code model_dump(include=model_fields_set)}). */
	record ConfigIn(Map<String, Object> campos) {
	}

	private static JsonNode objeto(JsonNode corpo, Erros erros) {
		return corpo == null ? null : Pydantic.objeto(erros, Pydantic.loc("body"), corpo);
	}

	/** O {@code Literal[...]} do pydantic: só o texto exato vale. */
	private static String literal(Erros erros, List<Object> loc, JsonNode no, List<String> valores) {
		if (no != null && no.isString() && valores.contains(no.asString())) {
			return no.asString();
		}
		erros.adicionar(loc, "Input should be " + descrever(valores));
		return null;
	}

	static String descrever(List<String> valores) {
		var citados = valores.stream().map(v -> "'" + v + "'").toList();
		if (citados.size() == 1) {
			return citados.getFirst();
		}
		return String.join(", ", citados.subList(0, citados.size() - 1)) + " or " + citados.getLast();
	}

	/** Texto constrangido (strip e tamanho): surrogate solto é {@code string_unicode}. */
	private static String texto(Erros erros, List<Object> loc, JsonNode no, boolean strip, @Nullable Integer minimo,
			@Nullable Integer maximo, @Nullable String padrao) {
		if (Pydantic.surrogateSolto(erros, loc, no)) {
			return null;
		}
		return Pydantic.texto(erros, loc, no, strip, minimo, maximo, padrao);
	}

	static String lerEstadoIn(JsonNode corpo, Erros erros) {
		JsonNode obj = objeto(corpo, erros);
		if (obj == null) {
			return null;
		}
		var loc = Pydantic.loc("body", "estado");
		JsonNode no = obj.get("estado");
		if (no == null) {
			Pydantic.faltando(erros, loc);
			return null;
		}
		return literal(erros, loc, no, ESTADOS);
	}

	static MensagemIn lerMensagemIn(JsonNode corpo, Erros erros) {
		JsonNode obj = objeto(corpo, erros);
		if (obj == null) {
			return null;
		}
		int antes = erros.tamanho();
		String chave = textoObrigatorio(erros, obj, "chave", LIMITE_CHAVE_RECEBIDA);
		String texto = textoObrigatorio(erros, obj, "texto", LIMITE_TEXTO_RECEBIDO);
		return erros.tamanho() > antes ? null : new MensagemIn(chave, texto);
	}

	private static String textoObrigatorio(Erros erros, JsonNode obj, String campo, int maximo) {
		var loc = Pydantic.loc("body", campo);
		JsonNode no = obj.get(campo);
		if (no == null) {
			Pydantic.faltando(erros, loc);
			return null;
		}
		return texto(erros, loc, no, false, null, maximo, null);
	}

	static BloqueioIn lerBloqueioIn(JsonNode corpo, Erros erros) {
		JsonNode obj = objeto(corpo, erros);
		if (obj == null) {
			return null;
		}
		int antes = erros.tamanho();
		String jid = null;
		String motivo = null;
		JsonNode no = obj.get("jid");
		if (no == null) {
			Pydantic.faltando(erros, Pydantic.loc("body", "jid"));
		}
		else {
			// str simples: aceita qualquer texto (o jid inválido é do normalizar_jid, depois do 404 do número)
			jid = Pydantic.texto(erros, Pydantic.loc("body", "jid"), no, false, null, null, null);
		}
		no = obj.get("motivo");
		if (no != null && !no.isNull()) {
			motivo = texto(erros, Pydantic.loc("body", "motivo"), no, true, null, LIMITE_MOTIVO, null);
		}
		return erros.tamanho() > antes ? null : new BloqueioIn(jid, motivo);
	}

	// --- ConfigIn ---

	/** {@code StrictInt} com ge/le: só inteiro do JSON (nada de texto, real ou booleano). */
	private static Integer inteiroEstrito(Erros erros, List<Object> loc, JsonNode no, int minimo, int maximo) {
		if (no == null || !no.isIntegralNumber()) {
			erros.adicionar(loc, "Input should be a valid integer");
			return null;
		}
		BigInteger valor = no.bigIntegerValue();
		if (valor.compareTo(BigInteger.valueOf(minimo)) < 0) {
			erros.adicionar(loc, "Input should be greater than or equal to " + minimo);
			return null;
		}
		if (valor.compareTo(BigInteger.valueOf(maximo)) > 0) {
			erros.adicionar(loc, "Input should be less than or equal to " + maximo);
			return null;
		}
		return valor.intValue();
	}

	private static final Set<String> CAMPOS = Set.of("modo", "limite_diario_usd", "agrupamento_s", "horario_json", "fuso",
			"carencia_s", "retorno_ia_min", "max_respostas_hora", "mensagem_transferencia", "max_turnos_ia", "grupo_interno_jid",
			"alerta_sem_resposta_min", "ia_instrucoes", "ia_base", "ia_modelo", "papel", "comandos_autorizados");

	static ConfigIn lerConfigIn(JsonNode corpo, Erros erros) {
		JsonNode obj = objeto(corpo, erros);
		if (obj == null) {
			return null;
		}
		int antes = erros.tamanho();
		var campos = new LinkedHashMap<String, Object>();
		var base = Pydantic.loc("body");
		JsonNode no;
		if ((no = obj.get("modo")) != null) {
			campos.put("modo", literal(erros, Pydantic.loc(base, "modo"), no, MODOS));
		}
		if ((no = obj.get("limite_diario_usd")) != null) {
			campos.put("limite_diario_usd",
					no.isNull() ? null : Pydantic.realEstrito(erros, Pydantic.loc(base, "limite_diario_usd"), no, 0.0));
		}
		if ((no = obj.get("agrupamento_s")) != null) {
			campos.put("agrupamento_s", inteiroEstrito(erros, Pydantic.loc(base, "agrupamento_s"), no, 2, 120));
		}
		if ((no = obj.get("horario_json")) != null) {
			var loc = Pydantic.loc(base, "horario_json");
			if (no.isObject()) {
				campos.put("horario_json", JsonDoPythonLido.ler(no.toString()));
			}
			else {
				erros.adicionar(loc, "Input should be a valid dictionary");
			}
		}
		if ((no = obj.get("fuso")) != null) {
			campos.put("fuso", texto(erros, Pydantic.loc(base, "fuso"), no, true, null, 64, null));
		}
		if ((no = obj.get("carencia_s")) != null) {
			campos.put("carencia_s", inteiroEstrito(erros, Pydantic.loc(base, "carencia_s"), no, 0, 1800));
		}
		if ((no = obj.get("retorno_ia_min")) != null) {
			campos.put("retorno_ia_min", inteiroEstrito(erros, Pydantic.loc(base, "retorno_ia_min"), no, 1, 1440));
		}
		if ((no = obj.get("max_respostas_hora")) != null) {
			campos.put("max_respostas_hora", inteiroEstrito(erros, Pydantic.loc(base, "max_respostas_hora"), no, 1, 500));
		}
		if ((no = obj.get("mensagem_transferencia")) != null) {
			campos.put("mensagem_transferencia",
					texto(erros, Pydantic.loc(base, "mensagem_transferencia"), no, true, 1, 500, null));
		}
		if ((no = obj.get("max_turnos_ia")) != null) {
			campos.put("max_turnos_ia", inteiroEstrito(erros, Pydantic.loc(base, "max_turnos_ia"), no, 2, 50));
		}
		if ((no = obj.get("grupo_interno_jid")) != null) {
			campos.put("grupo_interno_jid", no.isNull() ? null
					: texto(erros, Pydantic.loc(base, "grupo_interno_jid"), no, true, null, 100, PADRAO_GRUPO));
		}
		if ((no = obj.get("alerta_sem_resposta_min")) != null) {
			campos.put("alerta_sem_resposta_min", inteiroEstrito(erros, Pydantic.loc(base, "alerta_sem_resposta_min"), no, 1, 240));
		}
		if ((no = obj.get("ia_instrucoes")) != null) {
			campos.put("ia_instrucoes",
					no.isNull() ? null : texto(erros, Pydantic.loc(base, "ia_instrucoes"), no, true, null, LIMITE_IA_INSTRUCOES, null));
		}
		if ((no = obj.get("ia_base")) != null) {
			campos.put("ia_base",
					no.isNull() ? null : texto(erros, Pydantic.loc(base, "ia_base"), no, true, null, LIMITE_IA_BASE, null));
		}
		if ((no = obj.get("ia_modelo")) != null) {
			campos.put("ia_modelo",
					no.isNull() ? null : texto(erros, Pydantic.loc(base, "ia_modelo"), no, true, 1, 100, null));
		}
		if ((no = obj.get("papel")) != null) {
			campos.put("papel", literal(erros, Pydantic.loc(base, "papel"), no, PAPEIS));
		}
		if ((no = obj.get("comandos_autorizados")) != null) {
			campos.put("comandos_autorizados", autorizados(erros, Pydantic.loc(base, "comandos_autorizados"), no));
		}
		Pydantic.extraProibido(erros, base, obj, CAMPOS);
		return erros.tamanho() > antes ? null : new ConfigIn(campos);
	}

	/** {@code list[Annotated[str, max_length=40]]} com no máximo 200 itens (conferido depois dos itens). */
	private static List<String> autorizados(Erros erros, List<Object> loc, JsonNode no) {
		if (!no.isArray()) {
			erros.adicionar(loc, "Input should be a valid list");
			return null;
		}
		int antes = erros.tamanho();
		var itens = new ArrayList<String>();
		int i = 0;
		for (JsonNode item : no) {
			itens.add(texto(erros, Pydantic.loc(loc, i), item, false, null, 40, null));
			i++;
		}
		if (erros.tamanho() == antes && itens.size() > 200) {
			erros.adicionar(loc, "List should have at most 200 items after validation, not " + itens.size());
		}
		return itens;
	}

	// --- configuração estreita do cliente (spec P, P2, D6) ---

	/** Como o cliente escolhe a resposta da IA: os modos reais e o desligado. A sombra não é oferecida (volta como "acompanhado" e só a equipe muda). */
	static final List<String> COMO_RESPONDE = List.of("ia_primeiro", "humano_primeiro", "so_fora_do_horario", "desligado");
	/** A lista fechada de fusos do Brasil (D6). */
	static final List<String> FUSOS_DO_BRASIL = List.of("America/Sao_Paulo", "America/Noronha", "America/Belem", "America/Fortaleza", "America/Recife",
			"America/Araguaina", "America/Maceio", "America/Bahia", "America/Santarem", "America/Cuiaba", "America/Campo_Grande", "America/Manaus",
			"America/Porto_Velho", "America/Boa_Vista", "America/Rio_Branco", "America/Eirunepe");
	private static final Set<String> CAMPOS_DO_CLIENTE = Set.of("como_responde", "instrucoes", "informacoes", "horario", "fuso", "mensagem_ao_passar",
			"avisar_sem_resposta_min");

	/**
	 * O corpo do {@code PUT /api/cliente/atendimento/{numero_id}}: só os campos da D6, com as mesmas validações da config de hoje, e as chaves de saída já com os nomes das
	 * colunas ({@code modo}, {@code ia_instrucoes}, {@code ia_base}, {@code horario_json}, {@code fuso}, {@code mensagem_transferencia}, {@code alerta_sem_resposta_min}), para o mesmo
	 * caso de uso gravar. Outro campo, a sombra e o fuso fora da lista dão 422.
	 */
	static @Nullable ConfigIn lerConfigDoClienteIn(JsonNode corpo, Erros erros) {
		JsonNode obj = objeto(corpo, erros);
		if (obj == null) {
			return null;
		}
		int antes = erros.tamanho();
		var campos = new LinkedHashMap<String, Object>();
		var base = Pydantic.loc("body");
		JsonNode no;
		if ((no = obj.get("como_responde")) != null) {
			campos.put("modo", literal(erros, Pydantic.loc(base, "como_responde"), no, COMO_RESPONDE));
		}
		if ((no = obj.get("instrucoes")) != null) {
			campos.put("ia_instrucoes", no.isNull() ? null : texto(erros, Pydantic.loc(base, "instrucoes"), no, true, null, LIMITE_IA_INSTRUCOES, null));
		}
		if ((no = obj.get("informacoes")) != null) {
			campos.put("ia_base", no.isNull() ? null : texto(erros, Pydantic.loc(base, "informacoes"), no, true, null, LIMITE_IA_BASE, null));
		}
		if ((no = obj.get("horario")) != null) {
			if (no.isObject()) {
				campos.put("horario_json", JsonDoPythonLido.ler(no.toString()));
			}
			else {
				erros.adicionar(Pydantic.loc(base, "horario"), "Input should be a valid dictionary");
			}
		}
		if ((no = obj.get("fuso")) != null) {
			String fuso = texto(erros, Pydantic.loc(base, "fuso"), no, true, null, 64, null);
			if (fuso != null && !FUSOS_DO_BRASIL.contains(fuso)) {
				erros.adicionar(Pydantic.loc(base, "fuso"), "Input should be " + descrever(FUSOS_DO_BRASIL));
			}
			campos.put("fuso", fuso);
		}
		if ((no = obj.get("mensagem_ao_passar")) != null) {
			campos.put("mensagem_transferencia", texto(erros, Pydantic.loc(base, "mensagem_ao_passar"), no, true, 1, 500, null));
		}
		if ((no = obj.get("avisar_sem_resposta_min")) != null) {
			campos.put("alerta_sem_resposta_min", inteiroEstrito(erros, Pydantic.loc(base, "avisar_sem_resposta_min"), no, 1, 240));
		}
		Pydantic.extraProibido(erros, base, obj, CAMPOS_DO_CLIENTE);
		return erros.tamanho() > antes ? null : new ConfigIn(campos);
	}
}
