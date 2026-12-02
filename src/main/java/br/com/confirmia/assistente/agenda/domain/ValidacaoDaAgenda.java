package br.com.confirmia.assistente.agenda.domain;

import java.time.LocalTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

import br.com.confirmia.assistente.agenda.Agenda;
import br.com.confirmia.assistente.agenda.ErrosDeValidacao;
import br.com.confirmia.assistente.agenda.ModeloDeTexto;
import br.com.confirmia.assistente.agenda.Recurso;
import br.com.confirmia.assistente.agenda.Servico;
import br.com.confirmia.assistente.base.json.JsonDoPythonLido;
import br.com.confirmia.assistente.base.tempo.HorarioSemanal;

/**
 * As validações do Modelo (V44) no código, com a mensagem em português por campo; as mesmas existem como CHECK no banco. Cada método devolve o objeto normalizado (expediente em JSON
 * compacto e ordenado, fuso sem espaços nas pontas) ou lança {@link ErrosDeValidacao}.
 */
public final class ValidacaoDaAgenda {

	static final List<Integer> PASSOS = List.of(5, 10, 15, 20, 30, 60);
	/** A janela de envio padrão da agenda (08:00 a 20:00, 20:00 fora): a hora do aviso "sem confirmação" tem de caber nela. */
	public static final LocalTime JANELA_INICIO_PADRAO = LocalTime.of(8, 0);
	public static final LocalTime JANELA_FIM_PADRAO = LocalTime.of(20, 0);
	private static final Pattern HORA = Pattern.compile("([01][0-9]|2[0-3]):[0-5][0-9]");

	private ValidacaoDaAgenda() {
	}

	public static Agenda validar(Agenda a) {
		return validar(a, null);
	}

	/**
	 * Valida a agenda. Com a agenda {@code anterior} (a gravada), um texto de confirmação ou de lembrete que não mudou não é conferido de novo: o texto gravado antes das regras da AG5
	 * (sem {@code {dia}} ou {@code {hora}}) não pode travar o salvamento de outros campos.
	 */
	public static Agenda validar(Agenda a, @Nullable Agenda anterior) {
		return validar(a, anterior, JANELA_INICIO_PADRAO, JANELA_FIM_PADRAO);
	}

	/** O mesmo, com a janela de envio configurada ({@code assistente.agenda.envios.janela-inicio/fim}): a hora do aviso "sem confirmação" tem de estar dentro dela. */
	public static Agenda validar(Agenda a, @Nullable Agenda anterior, LocalTime janelaInicio, LocalTime janelaFim) {
		var erros = new LinkedHashMap<String, String>();
		texto(erros, "nome", a.nome(), 1, 60);
		String fuso = a.fuso();
		try {
			fuso = HorarioSemanal.validarFuso(a.fuso());
		}
		catch (HorarioSemanal.HorarioInvalido invalido) {
			erros.put("fuso", invalido.getMessage());
		}
		String expediente = normalizarExpediente(erros, "expediente", a.expedienteJson());
		if (!List.of("marca", "sugere", "desligada").contains(a.modoIa())) {
			erros.put("modo_ia", "use marca, sugere ou desligada");
		}
		faixa(erros, "antecedencia_min", a.antecedenciaMin(), 0, 10080, "minutos");
		faixa(erros, "horizonte_dias", a.horizonteDias(), 1, 90, "dias");
		if (!PASSOS.contains(a.passoMin())) {
			erros.put("passo_min", "use 5, 10, 15, 20, 30 ou 60 minutos");
		}
		faixa(erros, "ofertas", a.ofertas(), 1, 4, "opções");
		faixa(erros, "max_futuros_por_contato", a.maxFuturosPorContato(), 1, 10, "compromissos");
		faixa(erros, "ia_altera_ate_horas", a.iaAlteraAteHoras(), 0, 168, "horas");
		if (!List.of("equilibrio", "prioridade").contains(a.distribuicao())) {
			erros.put("distribuicao", "use equilibrio ou prioridade");
		}
		if (a.sugerirAposFaltas() != null) {
			faixa(erros, "sugerir_apos_faltas", a.sugerirAposFaltas(), 1, 20, "faltas");
		}
		faixa(erros, "pendente_validade_min", a.pendenteValidadeMin(), 5, 10080, "minutos");
		if (!HORA.matcher(a.confirmacaoHora()).matches()) {
			erros.put("confirmacao_hora", "informe a hora no formato HH:MM, de 00:00 a 23:59");
		}
		if (a.lembreteMinAntes() != null) {
			faixa(erros, "lembrete_min_antes", a.lembreteMinAntes(), 30, 1440, "minutos");
		}
		if (!HORA.matcher(a.avisoSemConfirmacaoHora()).matches()) {
			erros.put("aviso_sem_confirmacao_hora", "informe a hora no formato HH:MM, de 00:00 a 23:59");
		}
		else if (anterior == null || !a.avisoSemConfirmacaoHora().equals(anterior.avisoSemConfirmacaoHora())) {
			// Como nos textos, só se confere o que mudou: a hora gravada antes de a janela mudar não trava o salvamento de outros campos
			LocalTime hora = LocalTime.parse(a.avisoSemConfirmacaoHora());
			if (hora.isBefore(janelaInicio) || !hora.isBefore(janelaFim)) {
				// Fora da janela de envio o aviso nunca sairia (CAG5.6)
				erros.put("aviso_sem_confirmacao_hora",
						"informe uma hora entre " + janelaInicio + " e " + janelaFim.minusMinutes(1) + ", dentro da janela de envio");
			}
		}
		String textoConfirmacao = modelo(erros, "texto_confirmacao", a.textoConfirmacao(), anterior == null ? null : anterior.textoConfirmacao());
		String textoLembrete = modelo(erros, "texto_lembrete", a.textoLembrete(), anterior == null ? null : anterior.textoLembrete());
		if (!erros.isEmpty()) {
			throw new ErrosDeValidacao(erros);
		}
		return new Agenda(a.id(), a.nome().strip(), fuso, expediente, a.ativa(), a.modoIa(), a.antecedenciaMin(), a.horizonteDias(), a.passoMin(), a.ofertas(),
				a.maxFuturosPorContato(),
				a.iaAlteraAteHoras(), a.distribuicao(), a.sugerirAposFaltas(), a.pendenteValidadeMin(), a.confirmacaoAtiva(), a.confirmacaoHora(),
				a.lembreteMinAntes(),
				a.listaDeEspera(), textoConfirmacao, textoLembrete, a.avisoSemConfirmacaoHora());
	}

	public static Recurso validar(Recurso r) {
		var erros = new LinkedHashMap<String, String>();
		texto(erros, "nome", r.nome(), 1, 60);
		if (r.ordem() < 0) {
			erros.put("ordem", "não pode ser negativa");
		}
		String expediente = r.expedienteJson() == null ? null : normalizarExpediente(erros, "expediente", r.expedienteJson());
		if (!erros.isEmpty()) {
			throw new ErrosDeValidacao(erros);
		}
		return new Recurso(r.id(), r.agendaId(), r.tipo(), r.nome().strip(), expediente, r.ordem(), r.ativo());
	}

	public static Servico validar(Servico s) {
		var erros = new LinkedHashMap<String, String>();
		texto(erros, "nome", s.nome(), 1, 80);
		faixa(erros, "duracao_min", s.duracaoMin(), 5, 480, "minutos");
		faixa(erros, "intervalo_depois_min", s.intervaloDepoisMin(), 0, 120, "minutos");
		if (temNulo(s.notaParaIa())) {
			erros.put("nota_para_ia", "não pode conter o caractere nulo");
		}
		else if (s.notaParaIa().codePointCount(0, s.notaParaIa().length()) > 200) {
			erros.put("nota_para_ia", "use até 200 caracteres");
		}
		if ((s.pausaInicioMin() == null) != (s.pausaMin() == null)) {
			erros.put("pausa_min", "informe o começo e a duração da pausa, ou nenhum dos dois");
		}
		else if (s.pausaInicioMin() != null && s.pausaMin() != null) {
			int inicio = s.pausaInicioMin();
			int pausa = s.pausaMin();
			if (inicio < 5) {
				erros.put("pausa_inicio_min", "a pausa começa pelo menos 5 minutos depois do início do serviço");
			}
			if (pausa < 5) {
				erros.put("pausa_min", "a pausa dura pelo menos 5 minutos");
			}
			if (!erros.containsKey("pausa_inicio_min") && !erros.containsKey("pausa_min") && inicio + pausa > s.duracaoMin() - 5) {
				erros.put("pausa_min", "a pausa precisa terminar pelo menos 5 minutos antes do fim do serviço");
			}
		}
		if (!erros.isEmpty()) {
			throw new ErrosDeValidacao(erros);
		}
		return new Servico(s.id(), s.agendaId(), s.nome().strip(), s.duracaoMin(), s.pausaInicioMin(), s.pausaMin(), s.intervaloDepoisMin(), s.iaPodeMarcar(),
				s.notaParaIa(), s.ativo(),
				s.recursoIds());
	}

	/** O texto tem o caractere nulo (que o PostgreSQL não grava em texto)? */
	public static boolean temNulo(@Nullable String valor) {
		return valor != null && valor.indexOf('\u0000') >= 0;
	}

	/** O tamanho em pontos de código do texto sem os espaços das pontas: nome só de espaços não vale. */
	private static void texto(Map<String, String> erros, String campo, String valor, int min, int max) {
		if (temNulo(valor)) {
			erros.put(campo, "não pode conter o caractere nulo");
			return;
		}
		String limpo = valor.strip();
		int tamanho = limpo.codePointCount(0, limpo.length());
		if (tamanho < min || tamanho > max) {
			erros.put(campo, "informe de " + min + " a " + max + " caracteres");
		}
	}

	/** O modelo de texto da confirmação ou do lembrete (AG5, DG5.11): nulo vale o padrão; senão aparado e conferido por {@link ModeloDeTexto}. */
	private static @Nullable String modelo(Map<String, String> erros, String campo, @Nullable String valor, @Nullable String gravado) {
		if (valor == null) {
			return null;
		}
		if (valor.equals(gravado)) {
			return valor;
		}
		if (temNulo(valor)) {
			erros.put(campo, "não pode conter o caractere nulo");
			return valor;
		}
		var conferido = ModeloDeTexto.conferir(valor);
		if (conferido.erro() != null) {
			erros.put(campo, conferido.erro());
		}
		return conferido.texto();
	}

	private static void faixa(Map<String, String> erros, String campo, int valor, int min, int max, String unidade) {
		if (valor < min || valor > max) {
			erros.put(campo, "use de " + min + " a " + max + " " + unidade);
		}
	}

	/** O JSON compacto do expediente normalizado; no erro, a mensagem do {@link HorarioSemanal} vai para o campo. */
	private static String normalizarExpediente(Map<String, String> erros, String campo, String json) {
		try {
			Object lido = JsonDoPythonLido.ler(json == null || json.isBlank() ? "{}" : json);
			return JsonDoPythonLido.dumpsCompacto(HorarioSemanal.validarHorario(lido), false);
		}
		catch (HorarioSemanal.HorarioInvalido invalido) {
			erros.put(campo, invalido.getMessage());
		}
		catch (RuntimeException ilegivel) {
			erros.put(campo, "o horário não é um JSON válido");
		}
		return "{}";
	}
}
