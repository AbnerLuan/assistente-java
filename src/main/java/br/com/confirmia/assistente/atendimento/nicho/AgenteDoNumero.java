package br.com.confirmia.assistente.atendimento.nicho;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import br.com.confirmia.assistente.atendimento.ConfigDoAtendimento;
import br.com.confirmia.assistente.atendimento.IaNaNuvem;
import br.com.confirmia.assistente.atendimento.retomada.ConfiguracaoDaRetomada;
import br.com.confirmia.assistente.atendimento.retomada.RetomadaSaida;
import br.com.confirmia.assistente.atendimento.retomada.TentativaDaRetomada;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.equipe.ia.CamadasDaIa;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * O agente do número (spec I3): o que o número copiou do modelo do segmento e o que mudou desde então. Três operações: {@link #nascer} (o agente do número nasce do modelo
 * publicado, só no que está vazio), {@link #estado} (o que a ficha mostra: versão do cliente, "Modelo vN disponível" com a diferença, ajustes próprios x padrão) e
 * {@link #aplicarNovaVersao} (o "Aplicar", que só atualiza o que o cliente não mudou). "Não mudou" é comparar o valor do número com o do modelo na versão em que ele foi aplicado
 * ({@code nicho_versao}): igual (ou vazio) é do modelo, diferente é do cliente e nunca é sobrescrito aqui.
 */
@Component
@NoPerfilAtendimento
public class AgenteDoNumero {

	private static final Logger log = LoggerFactory.getLogger(AgenteDoNumero.class);
	private static final DateTimeFormatter SEGUNDOS = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss");
	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final String MENSAGEM_DEFAULT_DA_V1 = "Vou chamar um atendente para te ajudar, só um momento.";
	private static final String ROTA_CONFIG = "/api/atendimento/numeros/{numero_id}/config";
	private static final String ROTA_MODELO = "/api/atendimento/numeros/{numero_id}/modelo";
	public static final String ROTA_APLICAR = "/api/atendimento/numeros/{numero_id}/agente/aplicar";
	private static final int LIMITE_DO_HISTORICO = 30;

	/** O que o servidor assume quando o número não tem ajuste próprio (o padrão do esquema; a tela de ajustes padrão da equipe é da spec I2). */
	private static final Map<String, Object> PADRAO = padrao();

	private static Map<String, Object> padrao() {
		var m = new LinkedHashMap<String, Object>();
		m.put("ia_modelo", IaNaNuvem.MODELO_PADRAO);
		m.put("limite_diario_usd", 1.0);
		m.put("agrupamento_s", 8);
		m.put("carencia_s", 120);
		m.put("retorno_ia_min", 30);
		m.put("max_respostas_hora", ConfigDoAtendimento.MAX_RESPOSTAS_HORA_PADRAO);
		m.put("max_turnos_ia", 12);
		return java.util.Collections.unmodifiableMap(m);
	}

	/** Um campo em que o modelo mudou entre a versão do cliente e a publicada; {@code situacao}: {@code atualiza} (o cliente não mexeu) ou {@code mantem} (o cliente escreveu o dele). */
	@JsonPropertyOrder({"campo", "situacao", "antes", "depois"})
	public record Diferenca(@JsonProperty("campo") String campo, @JsonProperty("situacao") String situacao, @JsonProperty("antes") Object antes,
			@JsonProperty("depois") Object depois) {
	}

	@JsonPropertyOrder({"de", "para", "diferencas"})
	public record Atualizacao(@JsonProperty("de") int de, @JsonProperty("para") int para, @JsonProperty("diferencas") List<Diferenca> diferencas) {
	}

	@JsonPropertyOrder({"quando", "quem", "acao"})
	public record ItemDoHistorico(@JsonProperty("quando") String quando, @JsonProperty("quem") String quem, @JsonProperty("acao") String acao) {
	}

	/** O que a ficha mostra do agente do número. */
	@JsonPropertyOrder({"numero_id", "segmento", "nome_do_modelo", "versao_do_cliente", "versao_publicada", "atualizacao", "ajustes", "historico"})
	public record Estado(@JsonProperty("numero_id") long numeroId, @JsonProperty("segmento") @Nullable String segmento,
			@JsonProperty("nome_do_modelo") @Nullable String nomeDoModelo, @JsonProperty("versao_do_cliente") @Nullable Integer versaoDoCliente,
			@JsonProperty("versao_publicada") @Nullable Integer versaoPublicada, @JsonProperty("atualizacao") @Nullable Atualizacao atualizacao,
			@JsonProperty("ajustes") Map<String, Object> ajustes, @JsonProperty("historico") List<ItemDoHistorico> historico) {
	}

	/** O resultado do "Aplicar": o que foi atualizado e o que ficou como o cliente tinha. */
	@JsonPropertyOrder({"atualizados", "mantidos", "versao"})
	public record Aplicado(@JsonProperty("atualizados") List<String> atualizados, @JsonProperty("mantidos") List<String> mantidos,
			@JsonProperty("versao") int versao) {
	}

	private final ModelosPublicados modelos;
	private final CamadasDaIa camadas;
	private final AplicacaoDoModelo aplicacao;
	private final RegrasDoNicho regras;
	private final ConfigDoAtendimento configs;
	private final ConfiguracaoDaRetomada retomada;
	private final TransactionTemplate transacao;
	private final JdbcClient jdbc;
	private final Clock relogio;

	AgenteDoNumero(ModelosPublicados modelos, CamadasDaIa camadas, AplicacaoDoModelo aplicacao, RegrasDoNicho regras, ConfigDoAtendimento configs,
			ConfiguracaoDaRetomada retomada, TransactionTemplate transacao, JdbcClient jdbc, Clock relogio) {
		this.modelos = modelos;
		this.camadas = camadas;
		this.aplicacao = aplicacao;
		this.regras = regras;
		this.configs = configs;
		this.retomada = retomada;
		this.transacao = transacao;
		this.jdbc = jdbc;
		this.relogio = relogio;
	}

	/**
	 * O agente do número nasce do modelo publicado do segmento do cliente: copia instruções, base, mensagem e retomadas só onde o número está vazio e grava a versão. Sem
	 * segmento, com a chave do nicho desligada, sem modelo publicado ou com o número já ligado a um nicho, não faz nada. Nunca falha para quem chamou (criar o número e aprovar
	 * o cadastro vêm antes).
	 */
	public void nascer(long numeroId) {
		try {
			if (!regras.ativo()) {
				return;
			}
			Optional<String> segmento = camadas.segmentoDoClienteAtual();
			if (segmento.isEmpty() || modelos.publicado(segmento.get()).isEmpty()) {
				return;
			}
			configs.garantirConfig(numeroId);
			if (configs.config(numeroId).nicho() != null) {
				return;
			}
			aplicacao.aplicar(numeroId, segmento.get(), false, null, true);
		}
		catch (RuntimeException falha) {
			log.warn("O agente do número {} não nasceu do modelo ({})", numeroId, falha.getClass().getSimpleName());
		}
	}

	private static boolean vazio(@Nullable String texto, String... padroes) {
		return texto == null || texto.isBlank() || List.of(padroes).contains(texto.strip());
	}

	/** O valor do número é "do modelo" se está vazio ou igual ao exemplo da versão em que foi aplicado. */
	private static boolean naoMudou(@Nullable String atual, String exemplo, String... padroes) {
		return atual == null || vazio(atual, padroes) || atual.strip().equals(exemplo.strip());
	}

	private static boolean naoMudou(List<RetomadaSaida.Tentativa> atual, List<TentativaDaRetomada> exemplo) {
		if (atual.isEmpty()) {
			return true;
		}
		return atual.stream().map(t -> new TentativaDaRetomada(t.aposDias(), t.texto())).toList().equals(exemplo);
	}

	/** Os campos em que o modelo mudou de {@code de} para {@code para}, com o que o cliente mexeu. */
	private List<Diferenca> diferencas(ConfigDoAtendimento.Config config, RetomadaSaida retomadaAtual, ModeloDeNicho de, ModeloDeNicho para) {
		var saida = new ArrayList<Diferenca>();
		if (!de.instrucoes().equals(para.instrucoes())) {
			saida.add(
					new Diferenca(AplicacaoDoModelo.CAMPO_INSTRUCOES, naoMudou(config.iaInstrucoes(), de.instrucoes()) ? "atualiza" : "mantem", de.instrucoes(),
							para.instrucoes()));
		}
		if (!de.base().equals(para.base())) {
			saida.add(new Diferenca(AplicacaoDoModelo.CAMPO_BASE, naoMudou(config.iaBase(), de.base()) ? "atualiza" : "mantem", de.base(), para.base()));
		}
		if (!de.mensagemTransferencia().equals(para.mensagemTransferencia())) {
			boolean igual = naoMudou(config.mensagemTransferencia(), de.mensagemTransferencia(), ConfigDoAtendimento.MENSAGEM_TRANSFERENCIA_PADRAO,
					MENSAGEM_DEFAULT_DA_V1);
			saida.add(new Diferenca(AplicacaoDoModelo.CAMPO_MENSAGEM, igual ? "atualiza" : "mantem", de.mensagemTransferencia(), para.mensagemTransferencia()));
		}
		if (!de.tentativas().equals(para.tentativas())) {
			saida.add(new Diferenca(AplicacaoDoModelo.CAMPO_RETOMADA, naoMudou(retomadaAtual.tentativas(), de.tentativas()) ? "atualiza" : "mantem",
					de.tentativas(),
					para.tentativas()));
		}
		return saida;
	}

	/** O que a ficha mostra do agente do número. */
	public Estado estado(long numeroId) {
		ConfigDoAtendimento.Config config = configs.config(numeroId);
		String segmento = config.nicho();
		Integer versaoDoCliente = config.nichoVersao();
		ModeloDeNicho publicado = null;
		Atualizacao atualizacao = null;
		if (segmento != null) {
			publicado = modelos.publicado(segmento).orElse(null);
			if (publicado != null && versaoDoCliente != null && publicado.versao() > versaoDoCliente) {
				Optional<ModeloDeNicho> aplicado = modelos.daVersao(segmento, versaoDoCliente);
				if (aplicado.isPresent()) {
					atualizacao = new Atualizacao(versaoDoCliente, publicado.versao(), diferencas(config, retomada.ler(numeroId), aplicado.get(), publicado));
				}
			}
		}
		return new Estado(numeroId, segmento, publicado == null ? null : publicado.nome(), versaoDoCliente, publicado == null ? null : publicado.versao(),
				atualizacao,
				ajustes(config), historico(numeroId));
	}

	/** Próprio (vazio = o padrão) e padrão, lado a lado. */
	private static Map<String, Object> ajustes(ConfigDoAtendimento.Config c) {
		var proprios = new LinkedHashMap<String, Object>();
		proprios.put("ia_modelo", c.iaModelo() == null || c.iaModelo().isEmpty() ? null : c.iaModelo());
		proprios.put("limite_diario_usd",
				c.limiteDiarioUsd() == null || c.limiteDiarioUsd().equals(PADRAO.get("limite_diario_usd")) ? null : c.limiteDiarioUsd());
		proprios.put("agrupamento_s", diferenteDoPadrao("agrupamento_s", c.agrupamentoS()));
		proprios.put("carencia_s", diferenteDoPadrao("carencia_s", c.carenciaS()));
		proprios.put("retorno_ia_min", diferenteDoPadrao("retorno_ia_min", c.retornoIaMin()));
		proprios.put("max_respostas_hora", diferenteDoPadrao("max_respostas_hora", c.maxRespostasHora()));
		proprios.put("max_turnos_ia", diferenteDoPadrao("max_turnos_ia", c.maxTurnosIa()));
		var saida = new LinkedHashMap<String, Object>();
		saida.put("proprios", proprios);
		saida.put("padrao", PADRAO);
		return saida;
	}

	private static @Nullable Integer diferenteDoPadrao(String campo, int valor) {
		return Integer.valueOf(valor).equals(PADRAO.get(campo)) ? null : valor;
	}

	/** Quem mexeu na configuração, no modelo e na atualização do número, e quando (a auditoria do painel; nunca o conteúdo). */
	private List<ItemDoHistorico> historico(long numeroId) {
		return jdbc.sql(
				"SELECT criado_em, login, metodo, rota FROM painel_auditoria WHERE alvo ->> 'numero_id' = ? AND status < 300 AND ((metodo = 'PUT' AND rota = ?) "
						+ "OR (metodo = 'POST' AND rota IN (?, ?))) ORDER BY id DESC LIMIT " + LIMITE_DO_HISTORICO)
				.params(Long.toString(numeroId), ROTA_CONFIG, ROTA_MODELO, ROTA_APLICAR)
				.query((rs, n) -> new ItemDoHistorico(rs.getString("criado_em"), rs.getString("login"), acao(rs.getString("rota")))).list();
	}

	private static String acao(String rota) {
		return switch (rota) {
			case ROTA_CONFIG -> "Configuração alterada";
			case ROTA_MODELO -> "Modelo aplicado";
			default -> "Atualização do modelo aplicada";
		};
	}

	private static boolean comMarcador(String campo, ModeloDeNicho modelo) {
		return switch (campo) {
			case AplicacaoDoModelo.CAMPO_INSTRUCOES -> AplicacaoDoModelo.temMarcador(modelo.instrucoes());
			case AplicacaoDoModelo.CAMPO_BASE -> AplicacaoDoModelo.temMarcador(modelo.base());
			case AplicacaoDoModelo.CAMPO_MENSAGEM -> AplicacaoDoModelo.temMarcador(modelo.mensagemTransferencia());
			default -> modelo.tentativas().stream().anyMatch(t -> AplicacaoDoModelo.temMarcador(t.texto()));
		};
	}

	/**
	 * O "Aplicar" da ficha: atualiza para a versão publicada só o que o cliente não mudou (instruções, base, mensagem e retomada) e deixa o resto como está; a versão do número
	 * passa à publicada. 404 se o número não tem nicho ou o modelo não existe; 409 se já está na versão publicada ou se a publicada não é a {@code para} que a ficha viu (versao_mudou); 422 modelo_incompleto se um texto a copiar tem [...]. Numa transação, com a linha da config travada.
	 */
	public Aplicado aplicarNovaVersao(long numeroId, int para) {
		return transacao.execute(status -> {
			configs.garantirConfig(numeroId);
			jdbc.sql("SELECT numero_id FROM atendimento_config WHERE numero_id = ? FOR UPDATE").param(numeroId).query(Long.class).single();
			ConfigDoAtendimento.Config config = configs.config(numeroId);
			String segmento = config.nicho();
			Integer versaoDoCliente = config.nichoVersao();
			if (segmento == null || versaoDoCliente == null) {
				throw new ErroHttp(404, "numero_sem_modelo");
			}
			ModeloDeNicho publicado = modelos.publicado(segmento).orElseThrow(() -> new ErroHttp(404, "nicho_desconhecido"));
			if (publicado.versao() <= versaoDoCliente) {
				throw new ErroHttp(409, "modelo_ja_atualizado");
			}
			if (para != publicado.versao()) {
				throw new ErroHttp(409, "versao_mudou");
			}
			ModeloDeNicho aplicado = modelos.daVersao(segmento, versaoDoCliente).orElseThrow(() -> new ErroHttp(404, "versao_do_modelo_desconhecida"));
			RetomadaSaida retomadaAtual = retomada.ler(numeroId);
			var campos = new LinkedHashMap<String, Object>();
			var atualizados = new ArrayList<String>();
			var mantidos = new ArrayList<String>();
			List<Diferenca> diferencas = diferencas(config, retomadaAtual, aplicado, publicado);
			// Um texto que vai ser copiado e ainda tem marcador [...] a escrever recusa o Aplicar inteiro, antes de gravar qualquer coisa (como a aplicação manual)
			var incompletos = new ArrayList<String>();
			for (Diferenca d : diferencas) {
				if ("atualiza".equals(d.situacao()) && comMarcador(d.campo(), publicado)) {
					incompletos.add(d.campo());
				}
			}
			if (!incompletos.isEmpty()) {
				throw new AplicacaoDoModelo.ModeloIncompleto(incompletos);
			}
			for (Diferenca d : diferencas) {
				if ("mantem".equals(d.situacao())) {
					mantidos.add(d.campo());
					continue;
				}
				atualizados.add(d.campo());
				switch (d.campo()) {
					case AplicacaoDoModelo.CAMPO_INSTRUCOES -> campos.put(AplicacaoDoModelo.CAMPO_INSTRUCOES, publicado.instrucoes());
					case AplicacaoDoModelo.CAMPO_BASE -> campos.put(AplicacaoDoModelo.CAMPO_BASE, publicado.base());
					case AplicacaoDoModelo.CAMPO_MENSAGEM -> campos.put(AplicacaoDoModelo.CAMPO_MENSAGEM, publicado.mensagemTransferencia());
					default -> {
						// A retomada: troca só os textos; ligada ou desligada continua como o cliente deixou
						ObjectNode corpo = JSON.createObjectNode();
						corpo.put("ligada", retomadaAtual.ligada());
						var lista = corpo.putArray("tentativas");
						publicado.tentativas().forEach(t -> lista.addObject().put("apos_dias", t.aposDias()).put("texto", t.texto()));
						retomada.gravar(numeroId, corpo);
					}
				}
			}
			campos.put("nicho_versao", publicado.versao());
			campos.put("nicho_aplicado_em", LocalDateTime.now(relogio).truncatedTo(ChronoUnit.SECONDS).format(SEGUNDOS));
			configs.atualizarConfig(numeroId, campos);
			return new Aplicado(List.copyOf(atualizados), List.copyOf(mantidos), publicado.versao());
		});
	}
}
