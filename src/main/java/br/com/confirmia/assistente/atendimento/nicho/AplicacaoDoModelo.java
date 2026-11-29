package br.com.confirmia.assistente.atendimento.nicho;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import br.com.confirmia.assistente.atendimento.ConfigDoAtendimento;
import br.com.confirmia.assistente.atendimento.retomada.ConfiguracaoDaRetomada;
import br.com.confirmia.assistente.atendimento.retomada.RetomadaSaida;
import br.com.confirmia.assistente.auditoria.Auditoria;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.json.JsonDoPythonLido;
import br.com.confirmia.assistente.base.seguranca.Sessao;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Aplicar o modelo do nicho publicado (spec I3: lido do banco, não dos arquivos) a um número (D10), ação da equipe: copia as instruções, a base, a mensagem ao passar para a equipe e a retomada (sempre
 * desligada) do modelo para o número e grava {@code nicho}, {@code nicho_versao} e {@code nicho_aplicado_em}. Sem {@code sobrescrever}, só os campos
 * vazios são preenchidos (as mensagens padrão de número novo, a do código e a da V1, contam como vazias); com ele, os quatro são trocados e o "antes" volta para quem audita. As
 * regras do nicho não são copiadas: são lidas do modelo a cada pedido ({@link RegrasDoNicho}). Tudo numa transação, com a linha da config travada (FOR UPDATE), inclusive a linha do "antes" da
 * auditoria (falha nela desfaz a troca). Um texto a copiar com marcador {@code [...]} (o que a clínica ainda precisa escrever) recusa a aplicação
 * inteira: {@link ModeloIncompleto}, nada gravado. O modelo com marcador continua válido na subida; só a aplicação recusa.
 */
@Component
@NoPerfilAtendimento
public class AplicacaoDoModelo {

	public static final String CAMPO_INSTRUCOES = "ia_instrucoes";
	public static final String CAMPO_BASE = "ia_base";
	public static final String CAMPO_MENSAGEM = "mensagem_transferencia";
	public static final String CAMPO_RETOMADA = "retomada";
	private static final DateTimeFormatter SEGUNDOS = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss");
	private static final JsonMapper JSON = JsonMapper.builder().build();

	/**
	 * Marcador de texto a escrever: qualquer {@code [...]} de 1 a 80 caracteres, como {@code [A JU ESCREVE]}, {@code [A JU ESCREVE: procedimento 1]} ou o
	 * {@code [valor]} de "R$ [valor]" (a trava não depende de o marcador começar por "A ").
	 */
	private static final Pattern MARCADOR = Pattern.compile("\\[[^\\[\\]]{1,80}\\]");
	/** A frase que a V1 grava em número novo na coluna (default do schema); também conta como vazia. */
	private static final String MENSAGEM_DEFAULT_DA_V1 = "Vou chamar um atendente para te ajudar, só um momento.";
	private static final String ROTA_DO_ANTES = "/api/atendimento/numeros/{numero_id}/modelo#antes";

	/** 422 {@code {"detail":"modelo_incompleto: ia_base, retomada"}}: os campos que seriam copiados com marcador, no formato de erro de sempre. */
	public static class ModeloIncompleto extends ErroHttp {

		ModeloIncompleto(List<String> campos) {
			super(422, "modelo_incompleto: " + String.join(", ", campos));
		}
	}

	/** O que foi preenchido e, para a auditoria, o que havia antes nos campos trocados ({@code antes} só tem os campos preenchidos). */
	public record Aplicado(List<String> preenchidos, String nicho, int versao, Map<String, Object> antes) {
	}

	private final ModelosPublicados modelos;
	private final ConfigDoAtendimento configs;
	private final ConfiguracaoDaRetomada retomada;
	private final TransactionTemplate transacao;
	private final Auditoria auditoria;
	private final Clock relogio;
	private final JdbcClient jdbc;

	AplicacaoDoModelo(ModelosPublicados modelos, ConfigDoAtendimento configs, ConfiguracaoDaRetomada retomada, TransactionTemplate transacao,
			Auditoria auditoria,
			Clock relogio, JdbcClient jdbc) {
		this.modelos = modelos;
		this.configs = configs;
		this.retomada = retomada;
		this.transacao = transacao;
		this.auditoria = auditoria;
		this.relogio = relogio;
		this.jdbc = jdbc;
	}

	private static boolean vazio(@Nullable String texto, String... padroes) {
		return texto == null || texto.isBlank() || List.of(padroes).contains(texto);
	}

	private static Map<String, Object> comoMapa(RetomadaSaida r) {
		var m = new LinkedHashMap<String, Object>();
		m.put("ligada", r.ligada());
		m.put("tentativas", r.tentativas().stream().map(t -> Map.<String, Object>of("apos_dias", t.aposDias(), "texto", t.texto())).toList());
		return m;
	}

	private static boolean temMarcador(String texto) {
		return MARCADOR.matcher(texto).find();
	}

	/**
	 * O modelo desconhecido é 404 e o com marcador no que seria copiado é 422 (nada gravado). Com {@code sobrescrever} e uma sessão, o "antes" vai para a
	 * auditoria na mesma transação.
	 */
	public Aplicado aplicar(long numeroId, String nicho, boolean sobrescrever, @Nullable Sessao quem) {
		return aplicar(numeroId, nicho, sobrescrever, quem, false);
	}

	/**
	 * Com {@code nascimento} (spec I3: o agente do número nasce do modelo publicado ao conectar o número) o texto vai como está, marcador {@code [...]} e tudo: o cliente
	 * completa no painel, e o número nasce desligado. A aplicação manual da equipe continua recusando o modelo com marcador.
	 */
	public Aplicado aplicar(long numeroId, String nicho, boolean sobrescrever, @Nullable Sessao quem, boolean nascimento) {
		ModeloDeNicho modelo = modelos.publicado(nicho).orElseThrow(() -> new ErroHttp(404, "nicho_desconhecido"));
		return transacao.execute(status -> {
			// A linha da config fica travada até o fim: um PUT /config concorrente espera, e o que ele gravar antes é lido aqui (sem sobrescrever, não se perde)
			configs.garantirConfig(numeroId);
			jdbc.sql("SELECT numero_id FROM atendimento_config WHERE numero_id = ? FOR UPDATE").param(numeroId).query(Long.class).single();
			ConfigDoAtendimento.Config atual = configs.config(numeroId);
			RetomadaSaida retomadaAtual = retomada.ler(numeroId);
			var campos = new LinkedHashMap<String, Object>();
			var incompletos = new ArrayList<String>();
			var preenchidos = new ArrayList<String>();
			var antes = new LinkedHashMap<String, Object>();
			if (sobrescrever || vazio(atual.iaInstrucoes())) {
				campos.put(CAMPO_INSTRUCOES, modelo.instrucoes());
				if (temMarcador(modelo.instrucoes())) {
					incompletos.add(CAMPO_INSTRUCOES);
				}
				preenchidos.add(CAMPO_INSTRUCOES);
				antes.put(CAMPO_INSTRUCOES, atual.iaInstrucoes());
			}
			if (sobrescrever || vazio(atual.iaBase())) {
				campos.put(CAMPO_BASE, modelo.base());
				if (temMarcador(modelo.base())) {
					incompletos.add(CAMPO_BASE);
				}
				preenchidos.add(CAMPO_BASE);
				antes.put(CAMPO_BASE, atual.iaBase());
			}
			if (sobrescrever || vazio(atual.mensagemTransferencia(), ConfigDoAtendimento.MENSAGEM_TRANSFERENCIA_PADRAO, MENSAGEM_DEFAULT_DA_V1)) {
				campos.put(CAMPO_MENSAGEM, modelo.mensagemTransferencia());
				if (temMarcador(modelo.mensagemTransferencia())) {
					incompletos.add(CAMPO_MENSAGEM);
				}
				preenchidos.add(CAMPO_MENSAGEM);
				antes.put(CAMPO_MENSAGEM, atual.mensagemTransferencia());
			}
			boolean copiaRetomada = sobrescrever || retomadaAtual.tentativas().isEmpty();
			if (copiaRetomada && modelo.tentativas().stream().anyMatch(t -> temMarcador(t.texto()))) {
				incompletos.add(CAMPO_RETOMADA);
			}
			if (!nascimento && !incompletos.isEmpty()) {
				throw new ModeloIncompleto(incompletos);
			}
			campos.put("nicho", modelo.nicho());
			campos.put("nicho_versao", modelo.versao());
			campos.put("nicho_aplicado_em", LocalDateTime.now(relogio).truncatedTo(ChronoUnit.SECONDS).format(SEGUNDOS));
			configs.atualizarConfig(numeroId, campos);
			if (copiaRetomada) {
				ObjectNode corpo = JSON.createObjectNode();
				corpo.put("ligada", false);
				var lista = corpo.putArray("tentativas");
				modelo.tentativas().forEach(t -> lista.addObject().put("apos_dias", t.aposDias()).put("texto", t.texto()));
				retomada.gravar(numeroId, corpo);
				preenchidos.add(CAMPO_RETOMADA);
				antes.put(CAMPO_RETOMADA, comoMapa(retomadaAtual));
			}
			if (sobrescrever && quem != null) {
				var alvo = new LinkedHashMap<String, Object>();
				alvo.put("numero_id", numeroId);
				alvo.put("antes", antes);
				auditoria.registrarNaTransacao(quem, "POST", ROTA_DO_ANTES, JsonDoPythonLido.dumps(alvo, false), 200);
			}
			return new Aplicado(List.copyOf(preenchidos), modelo.nicho(), modelo.versao(), antes);
		});
	}
}
