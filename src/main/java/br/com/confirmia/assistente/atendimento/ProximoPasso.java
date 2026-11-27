package br.com.confirmia.assistente.atendimento;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

import br.com.confirmia.assistente.base.texto.PythonTexto;

/**
 * O resumo do pré-agendamento (spec "Atendimento que vende", fatia VP, D13): o que a IA coletou e passa à equipe junto com a transferência de motivo
 * {@link #MOTIVO}. Só nome, procedimento de interesse e preferência de horário; nunca o que o contato contou de saúde (D12.2). Cada campo tem até
 * {@link #LIMITE_CAMPO} caracteres, numa linha só (o texto vai a uma mensagem do grupo da equipe, linha a linha).
 */
public record ProximoPasso(String nome, String procedimento, String preferenciaHorario) {

	/** O motivo da transferência que carrega o resumo; novo em {@link Transferencias#AUTOMATICAS}. */
	public static final String MOTIVO = "pre_agendamento";
	public static final String CAMPO = "proximo_passo";
	public static final int LIMITE_CAMPO = 120;
	private static final Pattern QUEBRAS = Pattern.compile("[\r\n\u000b\u000c\u001c\u001d\u001e\u0085\u2028\u2029]+");

	/** O campo conferido: os três textos, não vazios, graváveis e de até {@link #LIMITE_CAMPO} caracteres; nenhum outro. Nulo se algo falta ou passa. */
	@Nullable
	public static ProximoPasso ler(@Nullable Object bruto) {
		if (!(bruto instanceof Map<?, ?> mapa) || mapa.size() != 3) {
			return null;
		}
		String nome = campo(mapa.get("nome"));
		String procedimento = campo(mapa.get("procedimento"));
		String preferencia = campo(mapa.get("preferencia_horario"));
		return nome == null || procedimento == null || preferencia == null ? null : new ProximoPasso(nome, procedimento, preferencia);
	}

	@Nullable
	private static String campo(@Nullable Object valor) {
		if (!(valor instanceof String texto) || !ContratoDaResposta.textoGravavel(texto) || texto.indexOf((char) 0) >= 0) {
			return null;
		}
		String limpo = PythonTexto.strip(QUEBRAS.matcher(texto).replaceAll(" "));
		return limpo.isEmpty() || PythonTexto.tamanho(limpo) > LIMITE_CAMPO ? null : limpo;
	}

	/** O resumo como guardado junto do pedido (a recuperação na subida o aplica). */
	public Map<String, Object> comoMapa() {
		var m = new LinkedHashMap<String, Object>();
		m.put("nome", nome);
		m.put("procedimento", procedimento);
		m.put("preferencia_horario", preferenciaHorario);
		return m;
	}

	/** A ferramenta {@code decidir} com o campo {@code proximo_passo} (só vai ao provedor com {@code assistente.proximo-passo.ativo}). */
	@SuppressWarnings("unchecked")
	static Map<String, Object> naFerramenta(Map<String, Object> base) {
		var esquema = new LinkedHashMap<String, Object>((Map<String, Object>) base.get("input_schema"));
		var propriedades = new LinkedHashMap<String, Object>((Map<String, Object>) esquema.get("properties"));
		var campos = new LinkedHashMap<String, Object>();
		for (String nome : new String[]{"nome", "procedimento", "preferencia_horario"}) {
			var texto = new LinkedHashMap<String, Object>();
			texto.put("type", "string");
			texto.put("minLength", 1);
			texto.put("maxLength", LIMITE_CAMPO);
			campos.put(nome, texto);
		}
		var resumo = new LinkedHashMap<String, Object>();
		resumo.put("type", "object");
		resumo.put("properties", campos);
		resumo.put("required", java.util.List.of("nome", "procedimento", "preferencia_horario"));
		resumo.put("additionalProperties", false);
		resumo.put("description", "Só em transferir: o pré-agendamento, quando o cliente quer marcar e você já coletou o nome, "
				+ "o procedimento de interesse e a preferência de horário. Só esses três dados, numa linha cada: nunca coloque aqui nada que o cliente "
				+ "tenha contado sobre saúde. Com este campo a transferência é registrada como pré-agendamento, e o texto de motivo fica de fora.");
		propriedades.put(CAMPO, resumo);
		esquema.put("properties", propriedades);
		var ferramenta = new LinkedHashMap<String, Object>(base);
		ferramenta.put("input_schema", java.util.Collections.unmodifiableMap(esquema));
		return java.util.Collections.unmodifiableMap(ferramenta);
	}
}
