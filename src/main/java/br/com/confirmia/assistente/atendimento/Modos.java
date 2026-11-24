package br.com.confirmia.assistente.atendimento;

import java.util.List;

import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * Quando o pedido ao provedor sai, conforme o modo do número (modos.py, spec 06). Só cálculo, sem banco: quem chama já leu a
 * config e a linha de estado da conversa, sob o lock dela.
 */
@Component
@NoPerfilAtendimento
public class Modos {

	/** Modos em que a resposta do provedor é enviada ao cliente. */
	public static final List<String> REAIS = List.of("ia_primeiro", "humano_primeiro", "so_fora_do_horario");
	public static final List<String> MOTIVOS_QUE_RESPONDEM = List.of("ia_primeiro", "humano_primeiro", "fora_do_horario",
			"fora_do_horario_sem_horario");

	private final HorarioComercial horario;

	Modos(HorarioComercial horario) {
		this.horario = horario;
	}

	public boolean real(String modo) {
		return REAIS.contains(modo);
	}

	private static String mais(String momento, int segundos) {
		return Tempo.mais(momento, java.time.Duration.ofSeconds(segundos));
	}

	/**
	 * O novo responder_em da conversa, depois de uma mensagem do cliente em {@code momento}; null = não agenda. Não confere o
	 * estado: o sombra ignora o estado, e os modos reais já conferiram.
	 */
	public String responderEm(ConfigDoAtendimento.Config cfg, EstadoDaConversa.LinhaDeEstado atual, String momento) {
		String modo = cfg.modo();
		String agrupado = mais(momento, cfg.agrupamentoS());
		if ("sombra".equals(modo) || "ia_primeiro".equals(modo)) {
			return agrupado;
		}
		if ("humano_primeiro".equals(modo)) {
			// A carência conta da primeira mensagem: as seguintes só empurram pelo agrupamento (mesmo com ela já vencida, se o
			// agendador não teve vaga: o cliente já esperou). Não sobra responder_em de antes do humano: a passagem para
			// 'humano' o zera (estado.py)
			if (atual != null && atual.responderEm() != null && !atual.responderEm().isEmpty()) {
				return atual.responderEm().compareTo(agrupado) >= 0 ? atual.responderEm() : agrupado;
			}
			return mais(momento, Math.max(cfg.agrupamentoS(), cfg.carenciaS()));
		}
		if ("so_fora_do_horario".equals(modo)) {
			return horario.dentroAgora(cfg) ? null : agrupado;
		}
		return null;
	}

	/**
	 * Spec 38 (D5): por que a IA responde, ou não, neste número, o primeiro motivo que vale. Só a regra do número; conversas
	 * silenciadas ou com o colaborador são exceções por conversa.
	 */
	public String motivoDaResposta(ConfigDoAtendimento.Config cfg, boolean ativo, boolean provedorOk, boolean dentro,
			boolean semHorario) {
		if (!ativo) {
			return "inativo";
		}
		if ("comandos".equals(cfg.papel())) {
			return "comandos";
		}
		String modo = cfg.modo();
		if ("desligado".equals(modo)) {
			return "desligado";
		}
		if ("sombra".equals(modo)) {
			return "sombra";
		}
		if (!provedorOk) {
			return "sem_provedor";
		}
		if ("ia_primeiro".equals(modo)) {
			return "ia_primeiro";
		}
		if ("humano_primeiro".equals(modo)) {
			return "humano_primeiro";
		}
		if (semHorario) {
			return "fora_do_horario_sem_horario";
		}
		return dentro ? "dentro_do_horario" : "fora_do_horario";
	}
}
