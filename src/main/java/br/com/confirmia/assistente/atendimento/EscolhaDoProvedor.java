package br.com.confirmia.assistente.atendimento;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.nucleo.AmbienteDoProcesso;
import br.com.confirmia.assistente.nucleo.Monotonico;
import br.com.confirmia.assistente.nucleo.NoPerfilAtendimento;
import br.com.confirmia.assistente.nucleo.PythonTexto;
import br.com.confirmia.assistente.nucleo.Segredos;

/**
 * Quem decide a resposta ao cliente (provedor.py, só a escolha, spec 12a D12): {@code empresa} (o endpoint ou o gateway, spec 13) ou
 * {@code nuvem} (a IA na Anthropic, spec 12b). Lido na subida: ATENDIMENTO_PROVEDOR (vazio ou ausente = empresa; outro valor derruba
 * a subida) e a presença da ANTHROPIC_API_KEY (obrigatória no nuvem; só a presença é conferida aqui, o valor nunca vai para
 * mensagem de erro nem log). Comparação sensível à caixa, como o Python.
 */
@Component
@NoPerfilAtendimento
public class EscolhaDoProvedor {

	private static final Logger log = LoggerFactory.getLogger(EscolhaDoProvedor.class);
	public static final String EMPRESA = "empresa";
	public static final String NUVEM = "nuvem";
	private static final List<String> PROVEDORES = List.of(EMPRESA, NUVEM);
	/** Aviso "uma vez por número por hora" (endpoint.AVISO_SEM_ENDPOINT_S). */
	private static final long AVISO_SEM_ENDPOINT_NANOS = 3600L * 1_000_000_000L;

	/** O ErroConfiguracao do provedor.py: derruba a subida. A mensagem nunca leva o valor lido. */
	public static class ErroConfiguracao extends IllegalStateException {

		public ErroConfiguracao(String mensagem) {
			super(mensagem);
		}
	}

	private final EmpresaDoAtendimento empresa;
	private final Monotonico monotonico;
	private final String provedor;
	/** Só a presença: a chave em si fica com o cliente da Anthropic (12b). */
	private final boolean chaveAnthropic;
	// Zerado na subida (D13): o mapa vive no bean
	private final Map<Long, Long> avisados = new HashMap<>();

	EscolhaDoProvedor(@Value("${assistente.atendimento.provedor:}") String valor, Segredos segredos, EmpresaDoAtendimento empresa,
			Monotonico monotonico, AmbienteDoProcesso ambiente) {
		this.empresa = empresa;
		this.monotonico = monotonico;
		String chave = segredos.anthropicApiKey();
		// A propriedade manda (a 12a e os testes dela); sem ela, a variável do processo (o AmbienteDoProcesso da 13a)
		String doAmbiente = ambiente.variaveis().get("ATENDIMENTO_PROVEDOR");
		this.provedor = lerProvedor(PythonTexto.strip(valor == null ? "" : valor).isEmpty() ? doAmbiente : valor, chave);
		this.chaveAnthropic = chave != null && !PythonTexto.strip(chave).isEmpty();
	}

	/** O provedor do ambiente, já validado. O valor recebido nunca vai para a mensagem de erro. */
	public String lerProvedor(String valor, String chaveAnthropic) {
		String limpo = PythonTexto.strip(valor == null ? "" : valor);
		String escolhido = limpo.isEmpty() ? EMPRESA : limpo;
		if (!PROVEDORES.contains(escolhido)) {
			throw new ErroConfiguracao("ATENDIMENTO_PROVEDOR precisa ser " + String.join(" ou ", PROVEDORES)
					+ " (ou ficar vazia, que é " + EMPRESA + ")");
		}
		if (NUVEM.equals(escolhido) && PythonTexto.strip(chaveAnthropic == null ? "" : chaveAnthropic).isEmpty()) {
			throw new ErroConfiguracao(
					"ATENDIMENTO_PROVEDOR=nuvem precisa da ANTHROPIC_API_KEY desta instalação no .env do atendimento");
		}
		return escolhido;
	}

	public boolean nuvemAtiva() {
		return NUVEM.equals(provedor);
	}

	/**
	 * O sombra e os modos com IA dependem disto. No nuvem, a chave; no empresa, o endpoint configurado (a chave da Anthropic não
	 * conta), ou o gateway, cuja subida já exigiu todas as variáveis.
	 */
	public boolean configurado() {
		if (nuvemAtiva()) {
			return chaveAnthropic;
		}
		return empresa.gatewayAtivo() || empresa.configurado();
	}

	/** Número em sombra ou modo com IA sem o provedor configurado: warning uma vez por número por hora. */
	public synchronized void avisarSemProvedor(long numeroId) {
		long agora = monotonico.nanos();
		Long ultimo = avisados.get(numeroId);
		if (ultimo != null && agora - ultimo < AVISO_SEM_ENDPOINT_NANOS) {
			return;
		}
		avisados.put(numeroId, agora);
		if (!nuvemAtiva()) {
			log.warn("Atendimento: número {} em modo sombra, mas o endpoint da empresa não está configurado "
					+ "(ATENDIMENTO_LLM_URL): nenhum pedido é feito", numeroId);
			return;
		}
		log.warn("Atendimento: número {} com IA, mas a IA na nuvem não está configurada (ANTHROPIC_API_KEY): "
				+ "nenhum pedido é feito", numeroId);
	}
}
