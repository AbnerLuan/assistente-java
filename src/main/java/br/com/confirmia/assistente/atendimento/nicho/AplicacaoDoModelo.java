package br.com.confirmia.assistente.atendimento.nicho;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import br.com.confirmia.assistente.atendimento.ConfigDoAtendimento;
import br.com.confirmia.assistente.atendimento.retomada.ConfiguracaoDaRetomada;
import br.com.confirmia.assistente.atendimento.retomada.RetomadaSaida;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Aplicar o modelo do nicho a um número (D10), ação da equipe: copia as instruções, a base, a mensagem ao passar para a equipe e a retomada (sempre
 * desligada) do modelo para o número e grava {@code nicho}, {@code nicho_versao} e {@code nicho_aplicado_em}. Sem {@code sobrescrever}, só os campos
 * vazios são preenchidos (a mensagem padrão de número novo conta como vazia); com ele, os quatro são trocados e o "antes" volta para quem audita. As
 * regras do nicho não são copiadas: são lidas do modelo a cada pedido ({@link RegrasDoNicho}). Tudo numa transação.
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

	/** O que foi preenchido e, para a auditoria, o que havia antes nos campos trocados ({@code antes} só tem os campos preenchidos). */
	public record Aplicado(List<String> preenchidos, String nicho, int versao, Map<String, Object> antes) {
	}

	private final ModelosDeNicho modelos;
	private final ConfigDoAtendimento configs;
	private final ConfiguracaoDaRetomada retomada;
	private final TransactionTemplate transacao;
	private final Clock relogio;

	AplicacaoDoModelo(ModelosDeNicho modelos, ConfigDoAtendimento configs, ConfiguracaoDaRetomada retomada, TransactionTemplate transacao, Clock relogio) {
		this.modelos = modelos;
		this.configs = configs;
		this.retomada = retomada;
		this.transacao = transacao;
		this.relogio = relogio;
	}

	private static boolean vazio(@Nullable String texto, @Nullable String padrao) {
		return texto == null || texto.isBlank() || texto.equals(padrao);
	}

	private static Map<String, Object> comoMapa(RetomadaSaida r) {
		var m = new LinkedHashMap<String, Object>();
		m.put("ligada", r.ligada());
		m.put("tentativas", r.tentativas().stream().map(t -> Map.<String, Object>of("apos_dias", t.aposDias(), "texto", t.texto())).toList());
		return m;
	}

	/** O modelo desconhecido é 404 (nada gravado). */
	public Aplicado aplicar(long numeroId, String nicho, boolean sobrescrever) {
		ModeloDeNicho modelo = modelos.modelo(nicho).orElseThrow(() -> new ErroHttp(404, "nicho_desconhecido"));
		return transacao.execute(status -> {
			ConfigDoAtendimento.Config atual = configs.config(numeroId);
			RetomadaSaida retomadaAtual = retomada.ler(numeroId);
			var campos = new LinkedHashMap<String, Object>();
			var preenchidos = new ArrayList<String>();
			var antes = new LinkedHashMap<String, Object>();
			if (sobrescrever || vazio(atual.iaInstrucoes(), null)) {
				campos.put(CAMPO_INSTRUCOES, modelo.instrucoes());
				preenchidos.add(CAMPO_INSTRUCOES);
				antes.put(CAMPO_INSTRUCOES, atual.iaInstrucoes());
			}
			if (sobrescrever || vazio(atual.iaBase(), null)) {
				campos.put(CAMPO_BASE, modelo.base());
				preenchidos.add(CAMPO_BASE);
				antes.put(CAMPO_BASE, atual.iaBase());
			}
			if (sobrescrever || vazio(atual.mensagemTransferencia(), ConfigDoAtendimento.MENSAGEM_TRANSFERENCIA_PADRAO)) {
				campos.put(CAMPO_MENSAGEM, modelo.mensagemTransferencia());
				preenchidos.add(CAMPO_MENSAGEM);
				antes.put(CAMPO_MENSAGEM, atual.mensagemTransferencia());
			}
			campos.put("nicho", modelo.nicho());
			campos.put("nicho_versao", modelo.versao());
			campos.put("nicho_aplicado_em", LocalDateTime.now(relogio).truncatedTo(ChronoUnit.SECONDS).format(SEGUNDOS));
			configs.atualizarConfig(numeroId, campos);
			if (sobrescrever || retomadaAtual.tentativas().isEmpty()) {
				ObjectNode corpo = JSON.createObjectNode();
				corpo.put("ligada", false);
				var lista = corpo.putArray("tentativas");
				modelo.tentativas().forEach(t -> lista.addObject().put("apos_dias", t.aposDias()).put("texto", t.texto()));
				retomada.gravar(numeroId, corpo);
				preenchidos.add(CAMPO_RETOMADA);
				antes.put(CAMPO_RETOMADA, comoMapa(retomadaAtual));
			}
			return new Aplicado(List.copyOf(preenchidos), modelo.nicho(), modelo.versao(), antes);
		});
	}
}
