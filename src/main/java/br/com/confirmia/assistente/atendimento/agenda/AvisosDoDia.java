package br.com.confirmia.assistente.atendimento.agenda;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.function.Predicate;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agenda.Agenda;
import br.com.confirmia.assistente.agenda.AvisosDaAgenda;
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
	private final AvisosDaAgenda avisos;
	private final AvisosAoDono dono;

	AvisosDoDia(ConsultasDaAgenda consultas, EnviosDaAgenda envios, AvisoAoGrupoDaAgenda grupo, AvisosDaAgenda avisos, AvisosAoDono dono) {
		this.consultas = consultas;
		this.envios = envios;
		this.grupo = grupo;
		this.avisos = avisos;
		this.dono = dono;
	}

	private String linha(CompromissoVisto v, ZoneId fuso) {
		Compromisso c = v.compromisso();
		return TextosDaAgenda.linhaDoAviso(TextosDaAgenda.horaDe(c.inicio(), fuso), c.contatoNome(), v.servicoNome());
	}

	/** "Ainda sem confirmação hoje" (a partir da hora da agenda): quem recebeu a confirmação do horário e não confirmou; dia sem ninguém pendente não gera aviso. */
	void semConfirmacao(Agenda agenda, long numeroId, Predicate<Compromisso> doNumero, ZoneId fuso, Instant agora) {
		if (!avisos.ligado("sem_confirmacao")) {
			return;
		}
		LocalTime hora = LocalTime.parse(agenda.avisoSemConfirmacaoHora());
		if (agora.atZone(fuso).toLocalTime().isBefore(hora)) {
			return;
		}
		LocalDate hoje = agora.atZone(fuso).toLocalDate();
		List<CompromissoVisto> todos = consultas.semConfirmacao(agenda.idGravado(), hoje);
		// O dono recebe a agenda inteira (uma vez por dia e telefone), com ou sem grupo (AG7, DG7.10)
		if (!todos.isEmpty()) {
			String textoDoDono = TextosDaAgenda.semConfirmacaoHoje(todos.stream().map(v -> linha(v, fuso)).toList());
			dono.avisarDoDia(hoje, SEM_CONFIRMACAO, () -> textoDoDono);
		}
		List<CompromissoVisto> pendentes = todos.stream().filter(v -> doNumero.test(v.compromisso())).toList();
		if (pendentes.isEmpty() || !grupo.podeAvisar(numeroId)) {
			return;
		}
		// O texto é montado antes de reservar o dia: uma falha aqui não gasta o aviso
		String texto = TextosDaAgenda.semConfirmacaoHoje(pendentes.stream().map(v -> linha(v, fuso)).toList());
		enviar(numeroId, hoje, SEM_CONFIRMACAO, texto);
	}

	/**
	 * O aviso das confirmações de amanhã que não saíram (teto, janela ou número fora do ar): montado a partir das linhas {@code pulada} do dia do fechamento (ontem e hoje) que ainda não
	 * começaram, e tentado a cada volta até sair, até o fim do dia seguinte ao fechamento ou o início do primeiro compromisso, o que vier antes. Os compromissos já foram pulados (sempre, no
	 * fechamento): aqui só se avisa. Reserva de outro laço em voo: nada a fazer nesta volta.
	 */
	void puladosDoDia(Agenda agenda, long numeroId, ZoneId fuso, Instant agora) {
		if (!grupo.podeAvisar(numeroId)) {
			return;
		}
		LocalDate hoje = agora.atZone(fuso).toLocalDate();
		for (LocalDate dia : List.of(hoje.minusDays(1), hoje)) {
			var puladas = consultas.confirmacoesPuladas(agenda.idGravado(), numeroId, dia, agora);
			if (puladas.isEmpty()) {
				continue;
			}
			// Só as linhas que o aviso mostra (30), e antes de reservar o dia: uma falha aqui não gasta o aviso
			var linhas = puladas.stream().limit(TextosDaAgenda.LINHAS_DO_AVISO).map(p -> linha(p.visto(), fuso)).toList();
			var motivos = puladas.stream().map(p -> p.motivo()).collect(java.util.stream.Collectors.toSet());
			enviar(numeroId, dia, TETO, TextosDaAgenda.naoEnviadas(motivos, puladas.size(), linhas));
		}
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
