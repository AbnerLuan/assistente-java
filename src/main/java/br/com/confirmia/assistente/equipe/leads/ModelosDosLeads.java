package br.com.confirmia.assistente.equipe.leads;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import br.com.confirmia.assistente.base.equipe.leads.Lead;
import br.com.confirmia.assistente.base.equipe.leads.LeadsDoSite;
import br.com.confirmia.assistente.base.equipe.leads.NumeroDeWhatsapp;
import br.com.confirmia.assistente.base.equipe.leads.PedidoDeLead;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import tools.jackson.databind.JsonNode;

/** Os corpos das rotas dos leads, na validação de sempre (422 com {@code loc}, campo extra proibido). */
final class ModelosDosLeads {

	static final List<String> STATUS = List.of(Lead.NOVO, Lead.EM_CONTATO, Lead.VIROU_CLIENTE, Lead.PERDIDO);
	static final List<String> MOTIVOS = List.of("sem_resposta", "sem_interesse", "preco", "fora_do_perfil", "pediu_para_nao_contatar", "outro");
	static final int LIMITE_DA_NOTA = 500;
	private static final int LIMITE_DO_VALOR_DA_CAMPANHA = 100;
	private static final Set<String> CHAVES_DA_CAMPANHA = Set.of("utm_source", "utm_medium", "utm_campaign", "utm_content", "utm_term", "fonte");
	private static final Set<String> CAMPOS_DO_SITE = Set.of("nome", "whatsapp", "nicho", "volume", "pagina", "campanha", "politica_versao", "site");
	private static final Set<String> CAMPOS_DA_MAO = Set.of("nome", "whatsapp", "nicho", "volume");
	private static final Set<String> CAMPOS_DA_MUDANCA = Set.of("status", "motivo_perda", "nota");
	private static final String PADRAO_DA_PAGINA = "/[A-Za-z0-9._~/%-]*";
	private static final String PADRAO_DA_VERSAO = "[A-Za-z0-9._-]+";

	private ModelosDosLeads() {
	}

	/** Só o campo isca, lido antes do resto: preenchido, o pedido é de robô (responde 202 sem validar nem gravar). */
	static boolean iscaPreenchida(JsonNode corpo) {
		if (!corpo.isObject()) {
			return false;
		}
		JsonNode site = corpo.get("site");
		return site != null && !site.isNull() && !(site.isString() && site.asString().isBlank());
	}

	/** O formulário do site. */
	static @Nullable PedidoDeLead lerDoSite(JsonNode corpo, Erros erros) {
		var base = Pydantic.loc("body");
		JsonNode obj = Pydantic.objeto(erros, base, corpo);
		if (obj == null) {
			return null;
		}
		int antes = erros.tamanho();
		String nome = nome(obj, base, erros);
		String whatsapp = whatsapp(obj, base, erros);
		String nicho = nicho(obj, base, erros);
		String volume = volume(obj, base, erros);
		String pagina = obrigatorio(obj, "pagina", base, erros, 1, 100, PADRAO_DA_PAGINA);
		Map<String, String> campanha = campanha(obj, base, erros);
		String versao = obrigatorio(obj, "politica_versao", base, erros, 1, 20, PADRAO_DA_VERSAO);
		Pydantic.extraProibido(erros, base, obj, CAMPOS_DO_SITE);
		return erros.tamanho() > antes ? null
				: new PedidoDeLead(Objects.requireNonNull(nome), Objects.requireNonNull(whatsapp), Objects.requireNonNull(nicho), volume,
						Objects.requireNonNull(pagina),
						campanha, Objects.requireNonNull(versao));
	}

	/** O cadastro à mão da equipe: os mesmos campos e regras, sem página, campanha nem versão (a página é {@code manual}). */
	static @Nullable PedidoDeLead lerAMao(JsonNode corpo, Erros erros) {
		var base = Pydantic.loc("body");
		JsonNode obj = Pydantic.objeto(erros, base, corpo);
		if (obj == null) {
			return null;
		}
		int antes = erros.tamanho();
		String nome = nome(obj, base, erros);
		String whatsapp = whatsapp(obj, base, erros);
		String nicho = nicho(obj, base, erros);
		String volume = volume(obj, base, erros);
		Pydantic.extraProibido(erros, base, obj, CAMPOS_DA_MAO);
		return erros.tamanho() > antes ? null
				: new PedidoDeLead(Objects.requireNonNull(nome), Objects.requireNonNull(whatsapp), Objects.requireNonNull(nicho), volume,
						PedidoDeLead.PAGINA_MANUAL, Map.of(),
						PedidoDeLead.PAGINA_MANUAL);
	}

	/** O PATCH: status, motivo da perda e nota, cada um só se veio. */
	static LeadsDoSite.@Nullable Alteracao lerMudanca(JsonNode corpo, Erros erros) {
		var base = Pydantic.loc("body");
		JsonNode obj = Pydantic.objeto(erros, base, corpo);
		if (obj == null) {
			return null;
		}
		int antes = erros.tamanho();
		String status = null;
		if (obj.has("status")) {
			status = Pydantic.literal(erros, Pydantic.loc(base, "status"), obj.get("status"), STATUS);
		}
		boolean motivoInformado = obj.has("motivo_perda");
		String motivo = null;
		if (motivoInformado && !obj.get("motivo_perda").isNull()) {
			motivo = Pydantic.literal(erros, Pydantic.loc(base, "motivo_perda"), obj.get("motivo_perda"), MOTIVOS);
		}
		boolean notaInformada = obj.has("nota");
		String nota = null;
		if (notaInformada && !obj.get("nota").isNull()) {
			nota = Pydantic.texto(erros, Pydantic.loc(base, "nota"), obj.get("nota"), true, null, LIMITE_DA_NOTA, null);
			if (nota != null && nota.isEmpty()) {
				nota = null;
			}
		}
		Pydantic.extraProibido(erros, base, obj, CAMPOS_DA_MUDANCA);
		return erros.tamanho() > antes ? null : new LeadsDoSite.Alteracao(status, motivoInformado, motivo, notaInformada, nota);
	}

	// --- os campos ---

	private static @Nullable String nome(JsonNode obj, List<Object> base, Erros erros) {
		var loc = Pydantic.loc(base, "nome");
		String nome = obrigatorio(obj, "nome", base, erros, 2, 60, null);
		if (nome != null) {
			String minusculo = nome.toLowerCase(Locale.ROOT);
			if (minusculo.contains("http") || minusculo.contains("www.") || minusculo.contains("<")) {
				erros.adicionar(loc, "Value error, o nome não pode ter link nem código");
				return null;
			}
		}
		return nome;
	}

	private static @Nullable String whatsapp(JsonNode obj, List<Object> base, Erros erros) {
		var loc = Pydantic.loc(base, "whatsapp");
		String texto = obrigatorio(obj, "whatsapp", base, erros, 1, 40, null);
		if (texto == null) {
			return null;
		}
		var numero = NumeroDeWhatsapp.normalizar(texto);
		if (numero.isEmpty()) {
			erros.adicionar(loc, "Value error, WhatsApp inválido: use o DDD e o número, como (42) 99999-9999");
			return null;
		}
		return numero.get();
	}

	private static @Nullable String nicho(JsonNode obj, List<Object> base, Erros erros) {
		var loc = Pydantic.loc(base, "nicho");
		if (!obj.has("nicho")) {
			Pydantic.faltando(erros, loc);
			return null;
		}
		return Pydantic.literal(erros, loc, obj.get("nicho"), PedidoDeLead.NICHOS);
	}

	/** Opcional: ausente, nulo ou vazio é "não informado" ({@code null}). */
	private static @Nullable String volume(JsonNode obj, List<Object> base, Erros erros) {
		JsonNode no = obj.get("volume");
		if (no == null || no.isNull() || (no.isString() && no.asString().isEmpty())) {
			return null;
		}
		return Pydantic.literal(erros, Pydantic.loc(base, "volume"), no, PedidoDeLead.VOLUMES);
	}

	/**
	 * A campanha: só as chaves permitidas (as outras, e {@code fbclid}/{@code gclid}, não são guardadas; só viram a {@code fonte} quando ela não veio). Valor que não é texto
	 * é ignorado e texto grande é cortado em 100: um valor ruim não pode custar o lead.
	 */
	private static Map<String, String> campanha(JsonNode obj, List<Object> base, Erros erros) {
		JsonNode no = obj.get("campanha");
		if (no == null || no.isNull()) {
			return Map.of();
		}
		if (Pydantic.objeto(erros, Pydantic.loc(base, "campanha"), no) == null) {
			return Map.of();
		}
		var saida = new LinkedHashMap<String, String>();
		for (String chave : List.of("utm_source", "utm_medium", "utm_campaign", "utm_content", "utm_term", "fonte")) {
			String valor = textoDaCampanha(no.get(chave));
			if (valor != null) {
				saida.put(chave, valor);
			}
		}
		if (!saida.containsKey("fonte")) {
			if (textoDaCampanha(no.get("fbclid")) != null) {
				saida.put("fonte", "meta");
			}
			else if (textoDaCampanha(no.get("gclid")) != null) {
				saida.put("fonte", "google");
			}
		}
		assert CHAVES_DA_CAMPANHA.containsAll(saida.keySet());
		return saida;
	}

	private static @Nullable String textoDaCampanha(@Nullable JsonNode no) {
		if (no == null || !no.isString()) {
			return null;
		}
		String texto = Pydantic.strip(no.asString());
		if (texto.isEmpty()) {
			return null;
		}
		int limite = texto.offsetByCodePoints(0, Math.min(LIMITE_DO_VALOR_DA_CAMPANHA, texto.codePointCount(0, texto.length())));
		return texto.substring(0, limite);
	}

	private static @Nullable String obrigatorio(JsonNode obj, String campo, List<Object> base, Erros erros, int minimo, int maximo, @Nullable String padrao) {
		if (!obj.has(campo)) {
			Pydantic.faltando(erros, Pydantic.loc(base, campo));
			return null;
		}
		return Pydantic.texto(erros, Pydantic.loc(base, campo), obj.get(campo), true, minimo, maximo, padrao);
	}
}
