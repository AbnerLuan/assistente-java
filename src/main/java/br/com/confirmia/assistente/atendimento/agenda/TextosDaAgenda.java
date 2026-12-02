package br.com.confirmia.assistente.atendimento.agenda;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;

import br.com.confirmia.assistente.agenda.ModeloDeTexto;

/**
 * As mensagens padrão da agenda (AG4): ao contato quando a equipe aprova, na recuperação depois de uma queda e no aviso ao grupo. Só dados do compromisso (serviço, horário e o nome
 * que o contato deu ao marcar); nunca texto do contato nem observação (CAG4.12).
 */
final class TextosDaAgenda {

	private static final List<String> SEMANA = List.of("segunda", "terça", "quarta", "quinta", "sexta", "sábado", "domingo");

	private TextosDaAgenda() {
	}

	/** O que entra nos textos da confirmação e do lembrete (AG5, DG5.11); {@code servico} e {@code profissional} nulos saem vazios. */
	record Valores(String nome, @Nullable String servico, String dia, String hora, @Nullable String profissional, String negocio) {

		Map<String, String> mapa() {
			var m = new HashMap<String, String>();
			m.put("nome", nome);
			m.put("servico", servico == null ? "" : servico);
			m.put("dia", dia);
			m.put("hora", hora);
			m.put("profissional", profissional == null ? "" : profissional);
			m.put("negocio", negocio);
			return m;
		}
	}

	/** O primeiro nome de quem marcou ({@code {nome}}); sem nome, vazio. */
	static String primeiroNome(String nomeCompleto) {
		String limpo = nomeCompleto.strip();
		int espaco = limpo.indexOf(' ');
		return espaco < 0 ? limpo : limpo.substring(0, espaco);
	}

	/** "amanhã, quinta, 12/12": o {@code {dia}} da confirmação da véspera. */
	static String diaDaConfirmacao(Instant inicio, ZoneId fuso) {
		var local = inicio.atZone(fuso);
		return "amanhã, " + SEMANA.get(local.getDayOfWeek().getValue() - 1) + ", " + String.format("%02d/%02d", local.getDayOfMonth(), local.getMonthValue());
	}

	/** O {@code {dia}} do lembrete: "hoje" se o compromisso é no dia do envio; saindo na véspera (lembrete com mais de 24 h de antecedência), "amanhã, quinta, 12/12" e, mais adiante, "quinta, 12/12". */
	static String diaDoLembrete(Instant inicio, Instant agora, ZoneId fuso) {
		var dia = inicio.atZone(fuso).toLocalDate();
		long dias = java.time.temporal.ChronoUnit.DAYS.between(agora.atZone(fuso).toLocalDate(), dia);
		if (dias <= 0) {
			return "hoje";
		}
		return dias == 1 ? diaDaConfirmacao(inicio, fuso) : semana(inicio, fuso);
	}

	private static String semana(Instant inicio, ZoneId fuso) {
		var local = inicio.atZone(fuso);
		return SEMANA.get(local.getDayOfWeek().getValue() - 1) + ", " + String.format("%02d/%02d", local.getDayOfMonth(), local.getMonthValue());
	}

	static String horaDe(Instant inicio, ZoneId fuso) {
		var local = inicio.atZone(fuso);
		return String.format("%02d:%02d", local.getHour(), local.getMinute());
	}

	/** A confirmação da véspera: o modelo do cliente, ou o padrão (que só leva o profissional quando a agenda tem mais de um ativo, DA14). */
	static String confirmacao(@Nullable String modelo, Valores v) {
		if (modelo != null) {
			return ModeloDeTexto.montar(modelo, v.mapa());
		}
		String de = v.servico() == null ? "" : " de " + v.servico();
		String com = v.profissional() == null ? "" : ", com " + v.profissional();
		String saudacao = v.nome().isBlank() ? "Oi!" : "Oi, " + v.nome() + "!";
		return saudacao + " Confirmando seu horário" + de + " " + v.dia() + ", às " + v.hora() + com
				+ ". Pode confirmar respondendo *sim*? Se precisar mudar, é só falar aqui.";
	}

	/** O lembrete do dia: o modelo do cliente, ou o padrão. */
	static String lembrete(@Nullable String modelo, Valores v) {
		if (modelo != null) {
			return ModeloDeTexto.montar(modelo, v.mapa());
		}
		String de = v.servico() == null ? "" : " de " + v.servico();
		return "Lembrete: seu horário" + de + " é " + v.dia() + " às " + v.hora() + ". Até já!";
	}

	static final int LINHAS_DO_AVISO = 30;

	/** O aviso das 08:30: uma linha por compromisso; passou de 30, o resto vira "e mais N, veja no painel". */
	static String semConfirmacaoHoje(List<String> linhas) {
		return "Ainda sem confirmação hoje:\n" + comLimite(linhas, linhas.size());
	}

	/** O aviso do limite diário: {@code mostradas} são as linhas dos primeiros (até 30), {@code quantas} o total que ficou sem confirmação. */
	static String limiteDoDia(int quantas, List<String> mostradas) {
		return "Não enviei " + quantas + " " + (quantas == 1 ? "confirmação" : "confirmações") + " de amanhã (limite diário do WhatsApp):\n"
				+ comLimite(mostradas, quantas);
	}

	/** O aviso de que a janela do dia fechou antes de as confirmações de amanhã saírem (o teto não era a causa). */
	static String janelaFechou(int quantas, List<String> mostradas) {
		return "Não enviei " + quantas + " " + (quantas == 1 ? "confirmação" : "confirmações") + " de amanhã: a janela de envio fechou:\n"
				+ comLimite(mostradas, quantas);
	}

	/** O aviso das confirmações de amanhã que não saíram: o texto certo para o(s) motivo(s) (só teto, só janela ou mistura, com o número fora do ar). */
	static String naoEnviadas(java.util.Set<String> motivos, int quantas, List<String> mostradas) {
		if (motivos.equals(java.util.Set.of("teto"))) {
			return limiteDoDia(quantas, mostradas);
		}
		if (motivos.equals(java.util.Set.of("janela"))) {
			return janelaFechou(quantas, mostradas);
		}
		return "Não enviei " + quantas + " " + (quantas == 1 ? "confirmação" : "confirmações")
				+ " de amanhã (limite diário, janela de envio fechada ou número fora do ar):\n" + comLimite(mostradas, quantas);
	}

	private static String comLimite(List<String> linhas, int total) {
		var saida = new ArrayList<>(linhas.subList(0, Math.min(linhas.size(), LINHAS_DO_AVISO)));
		if (total > saida.size()) {
			saida.add("e mais " + (total - saida.size()) + ", veja no painel");
		}
		return String.join("\n", saida);
	}

	/** A linha do aviso à equipe: "08:30 · nome · serviço" (nunca a observação). */
	static String linhaDoAviso(String hora, String nome, @Nullable String servico) {
		return hora + " · " + nome + " · " + (servico == null ? "horário" : servico);
	}

	static String confirmado(String servico, String texto) {
		return "Confirmado: " + servico + ", " + texto + ". Até lá!";
	}

	static String marcado(String texto) {
		return "Marcado: " + texto + ".";
	}

	static String remarcado(String texto) {
		return "Remarcado para " + texto + ".";
	}

	static String cancelado(String texto) {
		return "Cancelado o horário de " + texto + ".";
	}

	static String reservado(String texto) {
		return "Reservei " + texto + "; a equipe confirma e te aviso.";
	}

	static String avisoMarcado(String servico, String texto, String nome) {
		return "📅 Marcado pela IA: " + servico + " · " + texto + " · " + nome;
	}

	static String avisoRemarcado(String servico, String antes, String depois, String nome) {
		return "🔁 Remarcado pela IA: " + servico + " · de " + antes + " para " + depois + " · " + nome;
	}

	static String avisoCancelado(String servico, String texto, String nome) {
		return "❌ Cancelado pela IA: " + servico + " · " + texto + " · " + nome;
	}

	static String avisoAguardando(String servico, String texto, String nome) {
		return "⏳ Aguardando aprovação: " + servico + " · " + texto + " · " + nome + " (aprove no painel)";
	}

	static String avisoVenceu(String servico, String texto, String nome) {
		return "⌛ Venceu sem aprovação: " + servico + " · " + texto + " · " + nome;
	}
}
