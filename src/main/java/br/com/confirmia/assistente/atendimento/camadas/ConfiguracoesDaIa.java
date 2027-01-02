package br.com.confirmia.assistente.atendimento.camadas;

import br.com.confirmia.assistente.painel.ModeloComFerramentaForcada;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.atendimento.ConfigDoAtendimento.Config;
import br.com.confirmia.assistente.atendimento.ConfigDoAtendimento;
import br.com.confirmia.assistente.atendimento.EscolhaDoProvedor;
import br.com.confirmia.assistente.atendimento.IaNaNuvem;
import br.com.confirmia.assistente.atendimento.nicho.RegrasDoNicho;
import br.com.confirmia.assistente.atendimento.retomada.TentativaDaRetomada;
import br.com.confirmia.assistente.atendimento.retomada.ValidacaoDaRetomada;
import br.com.confirmia.assistente.base.cliente.PapelDaEquipe;
import br.com.confirmia.assistente.base.cliente.SessaoDaEquipe;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.equipe.ia.CamadasDaIa;
import br.com.confirmia.assistente.base.equipe.ia.EdicaoDasCamadas;
import br.com.confirmia.assistente.base.equipe.ia.EdicaoDasCamadas.VersaoDasRegras;
import br.com.confirmia.assistente.base.equipe.ia.EdicaoDasCamadas.VersaoDoModelo;
import br.com.confirmia.assistente.base.equipe.ia.PublicacaoDasCamadas;
import br.com.confirmia.assistente.base.equipe.ia.PublicacaoDasCamadas.ModeloParaPublicar;
import br.com.confirmia.assistente.base.equipe.PermissoesDaEquipe;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.painel.ClienteAnthropicModelos;
import br.com.confirmia.assistente.painel.Modelo;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Configurações › IA da equipe (spec I2): o que as três abas mostram e fazem sobre as camadas da I1. Regras fixas e modelos de segmento têm rascunho, prévia, publicação com
 * motivo, histórico e "voltar para a versão N" (que publica uma versão nova igual à escolhida); os ajustes padrão são publicados direto, também com motivo e histórico. Só o
 * administrador (o membro de papel {@code dono}, ou o membro com "pode publicar a IA" ligada pelo dono, V38) grava e publica ({@code 403 "administrador"}); os demais membros veem. Todo o SQL é de {@link EdicaoDasCamadas} e
 * {@link PublicacaoDasCamadas}.
 *
 * <p>Os ajustes padrão moram numa linha de {@code equipe.ia_modelo_segmento_versao} com a chave reservada {@link #SEGMENTO_DOS_AJUSTES}: não é segmento (nenhum número
 * aponta para ela, a lista de segmentos a esconde e as rotas de segmento a recusam), só reaproveita a versão com motivo e a regra de só inclusão sem migração nova.
 */
@Component
@NoPerfilAtendimento
public class ConfiguracoesDaIa {

	/** A chave reservada da linha que guarda os ajustes padrão. */
	public static final String SEGMENTO_DOS_AJUSTES = "ajustes_padrao";
	public static final int MAX_TEXTO = PublicacaoDasCamadas.MAX_TEXTO;
	static final String ADMINISTRADOR = "administrador";

	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final Pattern SEGMENTO = Pattern.compile("[a-z0-9_]{1,40}");
	/** Um trecho entre colchetes: o texto que alguém ainda precisa escrever. */
	private static final Pattern PENDENTE = Pattern.compile("\\[[^\\[\\]]+\\]");
	private static final int MAX_SECOES = 12;
	private static final int MAX_NOME = 80;
	private static final int MAX_MENSAGEM = 500;

	/** Um ajuste padrão: a chave de {@code atendimento_config}, o texto da tela, o tipo e os limites que a configuração do número já usa. */
	record Ajuste(String chave, String rotulo, String explicacao, String tipo, @Nullable Number minimo, @Nullable Number maximo, Object padrao) {
	}

	static final List<Ajuste> AJUSTES = List.of(
			new Ajuste("ia_modelo", "Modelo de IA", "O modelo que responde aos clientes de quem não escolheu outro.", "modelo", null, null,
					IaNaNuvem.MODELO_PADRAO),
			new Ajuste("limite_diario_usd", "Limite diário de custo (US$)",
					"Quanto a IA pode gastar por dia em cada número; passou, ela para até o dia seguinte.", "decimal", 0, 10000,
					1.0),
			new Ajuste("agrupamento_s", "Tempo para juntar mensagens (segundos)",
					"Quanto a IA espera o cliente terminar de escrever antes de responder tudo de uma vez.",
					"inteiro", 2, 120, 8),
			new Ajuste("carencia_s", "Espera depois que uma pessoa responde (segundos)",
					"Quanto a IA espera depois de uma pessoa da empresa escrever, antes de voltar a responder.",
					"inteiro", 0, 1800, 120),
			new Ajuste("retorno_ia_min", "Tempo para a IA voltar (minutos)",
					"Depois que uma pessoa assume a conversa, em quanto tempo sem resposta a IA volta a atender.",
					"inteiro", 1, 1440, 30),
			new Ajuste("max_respostas_hora", "Mensagens por hora", "O máximo de mensagens da IA por hora em cada número, somando as conversas.", "inteiro", 1,
					500,
					ConfigDoAtendimento.MAX_RESPOSTAS_HORA_PADRAO),
			new Ajuste("max_turnos_ia", "Respostas seguidas por conversa",
					"Quantas vezes a IA responde numa conversa em 24 horas, sem a equipe escrever, antes de passar para uma pessoa.", "inteiro",
					2, 50, 12));

	private final CamadasDaIa camadas;
	private final EdicaoDasCamadas edicao;
	private final PublicacaoDasCamadas publicacao;
	private final EscolhaDoProvedor provedor;
	private final ClienteAnthropicModelos modelos;
	private final RegrasDoNicho regrasDoNicho;
	private final Clock relogio;
	private final PermissoesDaEquipe permissoes;

	ConfiguracoesDaIa(CamadasDaIa camadas, EdicaoDasCamadas edicao, PublicacaoDasCamadas publicacao, EscolhaDoProvedor provedor,
			ClienteAnthropicModelos modelos, RegrasDoNicho regrasDoNicho,
			Clock relogio, PermissoesDaEquipe permissoes) {
		this.camadas = camadas;
		this.edicao = edicao;
		this.publicacao = publicacao;
		this.provedor = provedor;
		this.modelos = modelos;
		this.regrasDoNicho = regrasDoNicho;
		this.relogio = relogio;
		this.permissoes = permissoes;
	}

	// --- quem pode ---

	/** Quem grava e publica: o dono, ou o membro a quem o dono ligou "pode publicar a IA" (V38, CAI2.5). */
	public boolean administrador(SessaoDaEquipe membro) {
		return membro.papel() == PapelDaEquipe.DONO || permissoes.podePublicarIa(membro.membroId());
	}

	public void exigirAdministrador(SessaoDaEquipe membro) {
		if (!administrador(membro)) {
			throw new ErroHttp(403, ADMINISTRADOR);
		}
	}

	// --- leitura do JSON do corpo ---

	private static @Nullable String texto(JsonNode corpo, String campo, int maximo) {
		JsonNode no = corpo.get(campo);
		if (no == null || no.isNull()) {
			return null;
		}
		if (!no.isString()) {
			throw new ErroHttp(422, campo + "_invalido");
		}
		String valor = no.asString();
		if (valor.length() > maximo) {
			throw new ErroHttp(422, campo + "_longo_demais");
		}
		return valor;
	}

	private static String exigirMotivo(@Nullable String motivo) {
		if (motivo == null || motivo.isBlank()) {
			throw new ErroHttp(422, "motivo_obrigatorio");
		}
		String limpo = motivo.strip();
		if (limpo.length() < 3 || limpo.length() > 500) {
			throw new ErroHttp(422, "motivo_invalido");
		}
		return limpo;
	}

	private static @Nullable Integer inteiroOuNulo(JsonNode corpo, String campo) {
		JsonNode no = corpo.get(campo);
		if (no == null || no.isNull()) {
			return null;
		}
		if (!no.isIntegralNumber() || !no.canConvertToInt()) {
			throw new ErroHttp(422, campo + "_invalido");
		}
		return no.intValue();
	}

	private static boolean verdadeiro(JsonNode corpo, String campo) {
		JsonNode no = corpo.get(campo);
		if (no == null || no.isNull()) {
			return false;
		}
		if (!no.isBoolean()) {
			throw new ErroHttp(422, campo + "_invalido");
		}
		return no.booleanValue();
	}

	private static Map<String, Object> pessoa(int versao, String publicadoEm, @Nullable String publicadoPor, String motivo) {
		var m = new LinkedHashMap<String, Object>();
		m.put("versao", versao);
		m.put("publicado_em", publicadoEm);
		m.put("publicado_por", publicadoPor);
		m.put("motivo", motivo);
		return m;
	}

	private static JsonNode json(String texto) {
		return JSON.readTree(texto);
	}

	// --- regras fixas ---

	private Map<String, Object> versaoDeRegras(VersaoDasRegras v, boolean comTexto) {
		var m = pessoa(v.versao(), v.publicadoEm(), v.publicadoPor(), v.motivo());
		if (comTexto) {
			m.put("texto", v.texto());
		}
		m.put("tamanho", v.tamanho());
		return m;
	}

	public Map<String, Object> regrasFixas(SessaoDaEquipe membro) {
		var atual = edicao.ultimaDasRegras().orElseThrow(() -> new ErroHttp(500, "regras_fixas_sem_versao"));
		var saida = new LinkedHashMap<String, Object>();
		saida.put("publicada", versaoDeRegras(atual, true));
		saida.put("rascunho", edicao.rascunho(EdicaoDasCamadas.CAMADA_REGRAS_FIXAS).map(r -> {
			var m = new LinkedHashMap<String, Object>();
			m.put("texto", json(r.conteudo()).path("texto").asString(""));
			m.put("base_versao", r.baseVersao());
			m.put("atualizado_em", r.atualizadoEm());
			m.put("atualizado_por", r.atualizadoPor());
			return m;
		}).orElse(null));
		saida.put("pode_publicar", administrador(membro));
		saida.put("texto_max", MAX_TEXTO);
		return saida;
	}

	private static String textoDasRegras(JsonNode corpo, boolean obrigatorio) {
		String texto = texto(corpo, "texto", MAX_TEXTO);
		if (texto == null || texto.isBlank()) {
			if (obrigatorio) {
				throw new ErroHttp(422, "texto_obrigatorio");
			}
			return "";
		}
		return texto;
	}

	public Map<String, Object> salvarRascunhoDasRegras(SessaoDaEquipe membro, JsonNode corpo) {
		exigirAdministrador(membro);
		String texto = textoDasRegras(corpo, false);
		Integer base = inteiroOuNulo(corpo, "base_versao");
		var conteudo = JSON.createObjectNode();
		conteudo.put("texto", texto);
		edicao.gravarRascunho(EdicaoDasCamadas.CAMADA_REGRAS_FIXAS, conteudo.toString(), base, OffsetDateTime.now(relogio), membro.membroId());
		return regrasFixas(membro);
	}

	public void descartarRascunhoDasRegras(SessaoDaEquipe membro) {
		exigirAdministrador(membro);
		edicao.apagarRascunho(EdicaoDasCamadas.CAMADA_REGRAS_FIXAS);
	}

	/** Um contexto de exemplo montado com o texto (o do rascunho na tela) no lugar das regras fixas publicadas. */
	public Map<String, Object> previaDasRegras(JsonNode corpo) {
		String texto = textoDasRegras(corpo, true);
		var exemplo = exemplo("(instruções da empresa: entram aqui)", "(base de conhecimento da empresa: entra aqui)");
		return previa(IaNaNuvem.montarSystem(exemplo, null, texto.strip()));
	}

	public Map<String, Object> publicarRegras(SessaoDaEquipe membro, JsonNode corpo) {
		exigirAdministrador(membro);
		String texto = textoDasRegras(corpo, true);
		String motivo = exigirMotivo(texto(corpo, "motivo", 500));
		int nova = publicacao.publicarRegrasFixas(texto, motivo, membro.membroId(), inteiroOuNulo(corpo, "base_versao"));
		return resultadoDaPublicacao(nova);
	}

	public List<Map<String, Object>> historicoDasRegras() {
		return edicao.historicoDasRegras().stream().map(v -> versaoDeRegras(v, false)).toList();
	}

	public Map<String, Object> versaoDasRegras(int versao) {
		return versaoDeRegras(edicao.versaoDasRegras(versao).orElseThrow(() -> new ErroHttp(404, "versao_inexistente")), true);
	}

	public Map<String, Object> voltarRegras(SessaoDaEquipe membro, int versao, JsonNode corpo) {
		exigirAdministrador(membro);
		String motivo = exigirMotivo(texto(corpo, "motivo", 500));
		var antiga = edicao.versaoDasRegras(versao).orElseThrow(() -> new ErroHttp(404, "versao_inexistente"));
		int nova = publicacao.publicarRegrasFixas(antiga.texto(), motivo, membro.membroId());
		edicao.apagarRascunho(EdicaoDasCamadas.CAMADA_REGRAS_FIXAS);
		return resultadoDaPublicacao(nova);
	}

	private static Map<String, Object> resultadoDaPublicacao(int versao) {
		var m = new LinkedHashMap<String, Object>();
		m.put("versao", versao);
		return m;
	}

	private static Config exemplo(String instrucoes, String base) {
		return new Config(0L, "desligado", 0L, 1.0, 8, 120, 30, "{}", "America/Sao_Paulo", 30, 12, "", 10, "", "", instrucoes, base, "", "atendimento", "[]",
				null, null, null);
	}

	private static Map<String, Object> previa(List<Map<String, Object>> system) {
		var m = new LinkedHashMap<String, Object>();
		m.put("system", system);
		return m;
	}

	// --- modelos de segmento ---

	private static String segmentoValido(String segmento) {
		if (!SEGMENTO.matcher(segmento).matches() || SEGMENTO_DOS_AJUSTES.equals(segmento)) {
			throw new ErroHttp(422, "segmento_invalido");
		}
		return segmento;
	}

	private static String camada(String segmento) {
		return "segmento:" + segmento;
	}

	private Map<String, Object> usoNoCorpo(EdicaoDasCamadas.Uso uso) {
		var m = new LinkedHashMap<String, Object>();
		m.put("clientes", uso.clientes());
		m.put("numeros", uso.numeros());
		return m;
	}

	public List<Map<String, Object>> segmentos() {
		var uso = edicao.usoPorSegmento();
		var lista = new ArrayList<Map<String, Object>>();
		for (var s : edicao.segmentos(SEGMENTO_DOS_AJUSTES)) {
			var m = new LinkedHashMap<String, Object>();
			m.put("segmento", s.segmento());
			m.put("nome", s.nome());
			m.put("versao", s.versao());
			m.put("com_rascunho", s.comRascunho());
			var u = uso.getOrDefault(s.segmento(), EdicaoDasCamadas.Uso.NENHUM);
			m.put("clientes", u.clientes());
			m.put("numeros", u.numeros());
			lista.add(m);
		}
		return lista;
	}

	private Map<String, Object> modeloNoCorpo(VersaoDoModelo v, boolean completo) {
		var m = pessoa(v.versao(), v.publicadoEm(), v.publicadoPor(), v.motivo());
		m.put("nome", v.nome());
		if (completo) {
			m.put("regras", v.regras());
			m.put("instrucoes", v.instrucoes());
			m.put("base_secoes", json(v.baseSecoes()));
			m.put("retomadas", json(v.retomadas()));
			m.put("mensagem_transferencia", v.mensagemTransferencia());
			m.put("ajustes", json(v.ajustes()));
		}
		else {
			m.put("tamanho", v.regras().length() + v.instrucoes().length());
		}
		return m;
	}

	public Map<String, Object> segmento(SessaoDaEquipe membro, String segmento) {
		segmentoValido(segmento);
		var atual = edicao.ultimaDoSegmento(segmento);
		var rascunho = edicao.rascunho(camada(segmento));
		if (atual.isEmpty() && rascunho.isEmpty()) {
			throw new ErroHttp(404, "segmento_inexistente");
		}
		var saida = new LinkedHashMap<String, Object>();
		saida.put("segmento", segmento);
		saida.put("publicada", atual.map(v -> modeloNoCorpo(v, true)).orElse(null));
		saida.put("rascunho", rascunho.map(r -> {
			var m = new LinkedHashMap<String, Object>();
			JsonNode conteudo = json(r.conteudo());
			for (String campo : conteudo.propertyNames()) {
				m.put(campo, conteudo.get(campo));
			}
			m.put("base_versao", r.baseVersao());
			m.put("atualizado_em", r.atualizadoEm());
			m.put("atualizado_por", r.atualizadoPor());
			return m;
		}).orElse(null));
		saida.put("uso", usoNoCorpo(edicao.usoPorSegmento().getOrDefault(segmento, EdicaoDasCamadas.Uso.NENHUM)));
		saida.put("pode_publicar", administrador(membro));
		saida.put("texto_max", MAX_TEXTO);
		return saida;
	}

	/**
	 * O modelo como veio da tela. Para o rascunho ({@code estrito} falso) aceita o que ainda está incompleto, só conferindo o formato e os tamanhos; para publicar
	 * ({@code estrito}) exige tudo e usa as regras de sempre (retomadas, ajustes).
	 */
	ObjectNode modelo(JsonNode corpo, boolean estrito) {
		return modelo(corpo, estrito, null);
	}

	/** O mesmo; {@code modeloJaPublicado} é o {@code ia_modelo} da versão em vigor, que a conferência estrita aceita se vier igual (sem mudança). */
	private ObjectNode modelo(JsonNode corpo, boolean estrito, @Nullable String modeloJaPublicado) {
		var saida = JSON.createObjectNode();
		String nome = texto(corpo, "nome", MAX_NOME);
		String regras = texto(corpo, "regras", MAX_TEXTO);
		String instrucoes = texto(corpo, "instrucoes", MAX_TEXTO);
		String mensagem = texto(corpo, "mensagem_transferencia", MAX_MENSAGEM);
		if (estrito) {
			if (nome == null || nome.isBlank()) {
				throw new ErroHttp(422, "nome_obrigatorio");
			}
			if (regras == null || regras.isBlank()) {
				throw new ErroHttp(422, "regras_obrigatorio");
			}
			if (mensagem == null || mensagem.isBlank()) {
				throw new ErroHttp(422, "mensagem_transferencia_obrigatorio");
			}
		}
		saida.put("nome", nome == null ? "" : nome.strip());
		saida.put("regras", regras == null ? "" : regras.strip());
		saida.put("instrucoes", instrucoes == null ? "" : instrucoes.strip());
		saida.put("mensagem_transferencia", mensagem == null ? "" : mensagem.strip());
		saida.set("base_secoes", secoes(corpo.get("base_secoes"), estrito));
		saida.set("retomadas", retomadas(corpo.get("retomadas"), estrito));
		saida.set("ajustes", ajustes(corpo.get("ajustes"), estrito, modeloJaPublicado));
		return saida;
	}

	private static ArrayNode secoes(@Nullable JsonNode no, boolean estrito) {
		var saida = JSON.createArrayNode();
		if (no == null || no.isNull()) {
			return saida;
		}
		if (!no.isArray() || no.size() > MAX_SECOES) {
			throw new ErroHttp(422, "base_secoes_invalido");
		}
		var chaves = new HashSet<String>();
		for (JsonNode s : no) {
			String chave = s.isObject() ? texto(s, "chave", 40) : null;
			String titulo = s.isObject() ? texto(s, "titulo", MAX_NOME) : null;
			String texto = s.isObject() ? texto(s, "texto", MAX_TEXTO) : null;
			if (!s.isObject() || chave == null || !SEGMENTO.matcher(chave).matches() || !chaves.add(chave) || titulo == null || titulo.isBlank()
					|| (estrito && texto == null)) {
				throw new ErroHttp(422, "base_secoes_invalido");
			}
			var item = JSON.createObjectNode();
			item.put("chave", chave);
			item.put("titulo", titulo.strip());
			item.put("texto", texto == null ? "" : texto.strip());
			saida.add(item);
		}
		return saida;
	}

	private static ArrayNode retomadas(@Nullable JsonNode no, boolean estrito) {
		var saida = JSON.createArrayNode();
		if (no == null || no.isNull()) {
			return saida;
		}
		if (!no.isArray() || no.size() > ValidacaoDaRetomada.MAX_TENTATIVAS) {
			throw new ErroHttp(422, "tentativas_invalidas");
		}
		var lidas = new ArrayList<TentativaDaRetomada>();
		for (JsonNode t : no) {
			if (!t.isObject() || !t.path("apos_dias").isIntegralNumber() || !t.path("apos_dias").canConvertToInt() || !t.path("texto").isString()) {
				throw new ErroHttp(422, "tentativas_invalidas");
			}
			lidas.add(new TentativaDaRetomada(t.path("apos_dias").intValue(), t.path("texto").asString()));
		}
		for (TentativaDaRetomada t : estrito ? ValidacaoDaRetomada.tentativas(lidas, false) : lidas) {
			var item = JSON.createObjectNode();
			item.put("apos_dias", t.aposDias());
			item.put("texto", estrito ? t.texto() : t.texto().strip());
			saida.add(item);
		}
		return saida;
	}

	/** Os ajustes (do modelo ou os padrão): só as chaves conhecidas, cada uma no limite que a configuração do número já aplica. */
	private ObjectNode ajustes(@Nullable JsonNode no, boolean estrito, @Nullable String modeloJaPublicado) {
		var saida = JSON.createObjectNode();
		if (no == null || no.isNull()) {
			return saida;
		}
		if (!no.isObject()) {
			throw new ErroHttp(422, "ajustes_invalido");
		}
		for (String chave : no.propertyNames()) {
			Ajuste ajuste = AJUSTES.stream().filter(a -> a.chave().equals(chave)).findFirst().orElseThrow(() -> new ErroHttp(422, "ajuste_desconhecido"));
			JsonNode valor = no.get(chave);
			if (valor.isNull()) {
				continue;
			}
			switch (ajuste.tipo()) {
				case "modelo" -> {
					if (!valor.isString() || valor.asString().isBlank() || valor.asString().length() > 100) {
						throw new ErroHttp(422, "ajuste_invalido");
					}
					// Um modelo que já estava publicado segue valendo na republicação (o painel reenvia tudo); um recusado novo dá 422
					if (estrito && !valor.asString().equals(modeloJaPublicado)
							&& modelosAceitos().stream().noneMatch(m -> m.id().equals(valor.asString()))) {
						throw new ErroHttp(422, "modelo de IA desconhecido: escolha um da lista");
					}
					saida.put(chave, valor.asString());
				}
				case "decimal" -> {
					if (!valor.isNumber() || valor.doubleValue() < java.util.Objects.requireNonNull(ajuste.minimo()).doubleValue()
							|| valor.doubleValue() > java.util.Objects.requireNonNull(ajuste.maximo()).doubleValue()) {
						throw new ErroHttp(422, "ajuste_invalido");
					}
					saida.put(chave, valor.doubleValue());
				}
				default -> {
					if (!valor.isIntegralNumber() || !valor.canConvertToInt() || valor.intValue() < java.util.Objects.requireNonNull(ajuste.minimo()).intValue()
							|| valor.intValue() > java.util.Objects.requireNonNull(ajuste.maximo()).intValue()) {
						throw new ErroHttp(422, "ajuste_invalido");
					}
					saida.put(chave, valor.intValue());
				}
			}
		}
		return saida;
	}

	/** Os modelos que a equipe escolhe como padrão (spec X lote 4, DXL4.17): os três de uso corrente que aceitam ferramenta forçada e o padrão em vigor, se for outro. A publicação segue validando pela lista inteira. */
	private static final List<String> MODELOS_DA_EQUIPE = List.of("claude-sonnet-5", "claude-opus-5", "claude-haiku-4-5");

	private List<Modelo> modelosDaEquipe(String emVigor) {
		var lista = new ArrayList<Modelo>(ModeloComFerramentaForcada.filtrar(ClienteAnthropicModelos.MODELOS_RESERVA).stream()
				.filter(m -> MODELOS_DA_EQUIPE.contains(m.id())).toList());
		if (!emVigor.isBlank() && lista.stream().noneMatch(m -> m.id().equals(emVigor))) {
			lista.add(modelosAceitos().stream().filter(m -> m.id().equals(emVigor)).findFirst().orElse(new Modelo(emVigor, emVigor)));
		}
		return lista;
	}

	private List<Modelo> modelosAceitos() {
		return ModeloComFerramentaForcada
				.filtrar(provedor.nuvemAtiva() ? modelos.modelos() : ClienteAnthropicModelos.MODELOS_RESERVA);
	}

	private static String baseDeExemplo(JsonNode secoes) {
		var partes = new ArrayList<String>();
		for (JsonNode s : secoes) {
			partes.add("## " + s.path("titulo").asString() + "\n" + s.path("texto").asString());
		}
		return String.join("\n\n", partes);
	}

	private static boolean temTextoPendente(JsonNode modelo) {
		var textos = new ArrayList<String>();
		textos.add(modelo.path("regras").asString());
		textos.add(modelo.path("instrucoes").asString());
		textos.add(modelo.path("mensagem_transferencia").asString());
		modelo.path("base_secoes").forEach(s -> textos.add(s.path("titulo").asString() + "\n" + s.path("texto").asString()));
		modelo.path("retomadas").forEach(t -> textos.add(t.path("texto").asString()));
		return textos.stream().anyMatch(t -> PENDENTE.matcher(t).find());
	}

	/** O contexto de exemplo de um modelo (rascunho na tela): as regras fixas publicadas, as regras do segmento, as instruções e a base do modelo. */
	public Map<String, Object> previaDoSegmento(String segmento, JsonNode corpo) {
		segmentoValido(segmento);
		ObjectNode modelo = modelo(corpo, false);
		String regras = modelo.path("regras").asString();
		var config = exemplo(modelo.path("instrucoes").asString(), baseDeExemplo(modelo.path("base_secoes")));
		var system = IaNaNuvem.montarSystem(config, regras.isBlank() || !regrasDoNicho.ativo() ? null : regras, camadas.regrasFixasPublicadas().texto());
		return previa(system);
	}

	public Map<String, Object> salvarRascunhoDoSegmento(SessaoDaEquipe membro, String segmento, JsonNode corpo) {
		exigirAdministrador(membro);
		segmentoValido(segmento);
		ObjectNode modelo = modelo(corpo, false);
		Integer base = inteiroOuNulo(corpo, "base_versao");
		edicao.gravarRascunho(camada(segmento), modelo.toString(), base, OffsetDateTime.now(relogio), membro.membroId());
		return segmento(membro, segmento);
	}

	public void descartarRascunhoDoSegmento(SessaoDaEquipe membro, String segmento) {
		exigirAdministrador(membro);
		segmentoValido(segmento);
		edicao.apagarRascunho(camada(segmento));
	}

	private int publicarModelo(SessaoDaEquipe membro, String segmento, ObjectNode modelo, String motivo, boolean confirmouPendente,
			@Nullable Integer baseVersao) {
		if (temTextoPendente(modelo) && !confirmouPendente) {
			throw new ErroHttp(409, "texto_pendente");
		}
		int nova = publicacao.publicarSegmento(segmento, new ModeloParaPublicar(modelo.path("nome").asString(), modelo.path("regras").asString(),
				modelo.path("instrucoes").asString(), modelo.path("base_secoes").toString(), modelo.path("retomadas").toString(),
				modelo.path("mensagem_transferencia").asString(), modelo.path("ajustes").toString()), motivo, membro.membroId(), baseVersao);
		return nova;
	}

	/** Publica o modelo da tela. {@code texto_pendente} (409) se há trecho entre colchetes e a tela ainda não confirmou. */
	public Map<String, Object> publicarSegmento(SessaoDaEquipe membro, String segmento, JsonNode corpo) {
		exigirAdministrador(membro);
		segmentoValido(segmento);
		String motivo = exigirMotivo(texto(corpo, "motivo", 500));
		ObjectNode modelo = modelo(corpo, true, modeloPublicadoDe(segmento));
		return resultadoDaPublicacao(
				publicarModelo(membro, segmento, modelo, motivo, verdadeiro(corpo, "confirmar_texto_pendente"), inteiroOuNulo(corpo, "base_versao")));
	}

	public List<Map<String, Object>> historicoDoSegmento(String segmento) {
		segmentoValido(segmento);
		return edicao.historicoDoSegmento(segmento).stream().map(v -> modeloNoCorpo(v, false)).toList();
	}

	public Map<String, Object> versaoDoSegmento(String segmento, int versao) {
		segmentoValido(segmento);
		return modeloNoCorpo(edicao.versaoDoSegmento(segmento, versao).orElseThrow(() -> new ErroHttp(404, "versao_inexistente")), true);
	}

	public Map<String, Object> voltarSegmento(SessaoDaEquipe membro, String segmento, int versao, JsonNode corpo) {
		exigirAdministrador(membro);
		segmentoValido(segmento);
		String motivo = exigirMotivo(texto(corpo, "motivo", 500));
		var antiga = edicao.versaoDoSegmento(segmento, versao).orElseThrow(() -> new ErroHttp(404, "versao_inexistente"));
		var igual = JSON.createObjectNode();
		igual.put("nome", antiga.nome());
		igual.put("regras", antiga.regras());
		igual.put("instrucoes", antiga.instrucoes());
		igual.put("mensagem_transferencia", antiga.mensagemTransferencia());
		igual.set("base_secoes", json(antiga.baseSecoes()));
		igual.set("retomadas", json(antiga.retomadas()));
		igual.set("ajustes", json(antiga.ajustes()));
		return resultadoDaPublicacao(publicarModelo(membro, segmento, igual, motivo, verdadeiro(corpo, "confirmar_texto_pendente"), null));
	}

	// --- ajustes padrão ---

	private @Nullable String modeloPublicadoDe(String segmento) {
		return edicao.ultimaDoSegmento(segmento).map(v -> json(v.ajustes()).path("ia_modelo")).filter(JsonNode::isString)
				.map(JsonNode::asString).orElse(null);
	}

	private ObjectNode valoresEfetivos(@Nullable VersaoDoModelo publicada) {
		var valores = JSON.createObjectNode();
		JsonNode guardados = publicada == null ? JSON.createObjectNode() : json(publicada.ajustes());
		for (Ajuste a : AJUSTES) {
			JsonNode v = guardados.get(a.chave());
			if (v != null && !v.isNull()) {
				valores.set(a.chave(), v);
			}
			else if (a.padrao() instanceof Double d) {
				valores.put(a.chave(), d);
			}
			else if (a.padrao() instanceof Integer i) {
				valores.put(a.chave(), i);
			}
			else {
				valores.put(a.chave(), String.valueOf(a.padrao()));
			}
		}
		return valores;
	}

	public Map<String, Object> ajustesPadrao(SessaoDaEquipe membro) {
		var atual = edicao.ultimaDoSegmento(SEGMENTO_DOS_AJUSTES);
		var saida = new LinkedHashMap<String, Object>();
		saida.put("publicada", atual.map(v -> pessoa(v.versao(), v.publicadoEm(), v.publicadoPor(), v.motivo())).orElse(null));
		var valores = valoresEfetivos(atual.orElse(null));
		saida.put("valores", valores);
		var campos = new ArrayList<Map<String, Object>>();
		for (Ajuste a : AJUSTES) {
			var c = new LinkedHashMap<String, Object>();
			c.put("chave", a.chave());
			c.put("rotulo", a.rotulo());
			c.put("explicacao", a.explicacao());
			c.put("tipo", a.tipo());
			c.put("minimo", a.minimo());
			c.put("maximo", a.maximo());
			c.put("padrao", a.padrao());
			campos.add(c);
		}
		saida.put("campos", campos);
		saida.put("modelos", modelosDaEquipe(valores.path("ia_modelo").isString() ? valores.path("ia_modelo").asString() : "").stream()
				.map(m -> Map.of("id", m.id(), "nome", m.nome())).toList());
		saida.put("historico", edicao.historicoDoSegmento(SEGMENTO_DOS_AJUSTES).stream().map(v -> {
			var m = pessoa(v.versao(), v.publicadoEm(), v.publicadoPor(), v.motivo());
			m.put("ajustes", json(v.ajustes()));
			return m;
		}).toList());
		saida.put("pode_publicar", administrador(membro));
		return saida;
	}

	/** Publica os ajustes padrão como uma versão nova; os que não vierem voltam ao valor de fábrica. */
	public Map<String, Object> publicarAjustesPadrao(SessaoDaEquipe membro, JsonNode corpo) {
		exigirAdministrador(membro);
		String motivo = exigirMotivo(texto(corpo, "motivo", 500));
		JsonNode enviados = corpo.get("ajustes");
		if (enviados == null || !enviados.isObject()) {
			throw new ErroHttp(422, "ajustes_obrigatorio");
		}
		ObjectNode validos = ajustes(enviados, true, modeloPublicadoDe(SEGMENTO_DOS_AJUSTES));
		publicacao.publicarSegmento(SEGMENTO_DOS_AJUSTES,
				new ModeloParaPublicar("Ajustes padrão", "Esta linha só guarda os ajustes padrão da IA; não é um segmento.", "", "[]",
						"[]", "", validos.toString()),
				motivo, membro.membroId(), inteiroOuNulo(corpo, "base_versao"));
		return ajustesPadrao(membro);
	}
}
