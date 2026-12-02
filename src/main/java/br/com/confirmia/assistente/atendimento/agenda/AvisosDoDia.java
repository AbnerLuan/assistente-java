package br.com.confirmia.assistente.atendimento.agenda;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Predicate;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agenda.Agenda;
import br.com.confirmia.assistente.agenda.Compromisso;
import br.com.confirmia.assistente.agenda.CompromissoVisto;
import br.com.confirmia.assistente.agenda.ConsultasDaAgenda;
import br.com.confirmia.assistente.agenda.EnviosDaAgenda;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * Os avisos do dia à equipe, no grupo interno de cada número da agenda (AG5, DG5.8): "ainda sem confirmação hoje" na hora configurada (padrão 08:30) e "não enviei N confirmações de
 * amanhã" quando o teto do dia segurou. Cada um é reservado em {@code agenda_aviso_do_dia} antes (uma vez por dia por número, mesmo com vários laços) e só sai se o número tem grupo. Só
 * hora, nome e serviço; nunca a {@code observacao} nem o telefone. Nunca cancela nada.
 */
@Component
@NoPerfilAtendimento
class AvisosDoDia {

	private static final Logger log = LoggerFactory.getLogger(AvisosDoDia.class);
	static final String SEM_CONFIRMACAO = "sem_confirmacao";
	static final String TETO = "teto";

	private final ConsultasDaAgenda consultas;
	private final EnviosDaAgenda envios;
	private final AvisoAoGrupoDaAgenda grupo;

	AvisosDoDia(ConsultasDaAgenda consultas, EnviosDaAgenda envios, AvisoAoGrupoDaAgenda grupo) {
		this.consultas = consultas;
		this.envios = envios;
		this.grupo = grupo;
	}

	private String linha(CompromissoVisto v, ZoneId fuso) {
		Compromisso c = v.compromisso();
		return TextosDaAgenda.linhaDoAviso(TextosDaAgenda.horaDe(c.inicio(), fuso), c.contatoNome(), v.servicoNome());
	}

	/** "Ainda sem confirmação hoje" (a partir da hora da agenda): quem recebeu a confirmação do horário e não confirmou; dia sem ninguém pendente não gera aviso. */
	void semConfirmacao(Agenda agenda, long numeroId, Predicate<Compromisso> doNumero, ZoneId fuso, Instant agora) {
		LocalTime hora = LocalTime.parse(agenda.avisoSemConfirmacaoHora());
		if (agora.atZone(fuso).toLocalTime().isBefore(hora)) {
			return;
		}
		LocalDate hoje = agora.atZone(fuso).toLocalDate();
		List<CompromissoVisto> pendentes = consultas.semConfirmacao(agenda.idGravado(), hoje).stream().filter(v -> doNumero.test(v.compromisso())).toList();
		if (pendentes.isEmpty() || !grupo.podeAvisar(numeroId)) {
			return;
		}
		// O texto é montado antes de reservar o dia: uma falha aqui não gasta o aviso
		String texto = TextosDaAgenda.semConfirmacaoHoje(pendentes.stream().map(v -> linha(v, fuso)).toList());
		enviar(numeroId, hoje, SEM_CONFIRMACAO, texto);
	}

	/** "Não enviei N confirmações de amanhã (limite diário)": os pulados por teto, uma vez por dia por número. */
	boolean teto(long numeroId, List<Compromisso> pulados, ZoneId fuso, Instant agora) {
		return avisoDosPulados(numeroId, pulados, fuso, agora, TextosDaAgenda::limiteDoDia);
	}

	/** "Não enviei N confirmações de amanhã: a janela de envio fechou": os pulados sem que o teto fosse a causa; ocupa o mesmo aviso do dia que o do teto. */
	boolean janela(long numeroId, List<Compromisso> pulados, ZoneId fuso, Instant agora) {
		return avisoDosPulados(numeroId, pulados, fuso, agora, TextosDaAgenda::janelaFechou);
	}

	/** Falso se o aviso falhou e ficou para a próxima volta: quem chama não dá os compromissos por pulados ainda (a janela fechada impede que saiam). */
	private boolean avisoDosPulados(long numeroId, List<Compromisso> pulados, ZoneId fuso, Instant agora, BiFunction<Integer, List<String>, String> texto) {
		if (pulados.isEmpty() || !grupo.podeAvisar(numeroId)) {
			return true;
		}
		LocalDate hoje = agora.atZone(fuso).toLocalDate();
		// Só as linhas que o aviso mostra (30) leem o nome do serviço, e antes de reservar o dia
		var linhas = pulados.stream().limit(TextosDaAgenda.LINHAS_DO_AVISO).map(c -> linha(consultas.compromisso(c.id()), fuso)).toList();
		return enviar(numeroId, hoje, TETO, texto.apply(pulados.size(), linhas));
	}

	/**
	 * Reserva o aviso do dia e o envia. Se o envio não saiu (falhou, sem grupo, exceção), a reserva é solta e a próxima volta tenta de novo; {@code incerta} fica reservado (pode ter saído:
	 * nunca se reenvia).
	 */
	private boolean enviar(long numeroId, LocalDate dia, String tipo, String texto) {
		if (!envios.reservarAvisoDoDia(numeroId, dia, tipo)) {
			return true;
		}
		String desfecho;
		try {
			desfecho = grupo.avisarODia(numeroId, texto);
		}
		catch (RuntimeException falha) {
			envios.liberarAvisoDoDia(numeroId, dia, tipo);
			throw falha;
		}
		boolean naoSaiu = "falhou".equals(desfecho) || AvisoAoGrupoDaAgenda.SEM_GRUPO.equals(desfecho);
		if (naoSaiu) {
			envios.liberarAvisoDoDia(numeroId, dia, tipo);
		}
		log.info("Agenda: aviso '{}' do número {}: {}", tipo, numeroId, desfecho);
		return !"falhou".equals(desfecho);
	}
}
