package br.com.confirmia.assistente.atendimento;

import java.util.List;

/**
 * A única resposta a "a IA responde agora neste número?" (spec U5 lote 2, U4): função pura, sem banco nem relógio. Quem lê os fatos
 * é o {@link LeitorDaRespostaDaIa}. Só a regra do número; conversa em outro estado, contato ignorado e limite diário da conversa
 * são exceções por conversa e ficam no envio ({@code PreparacaoDoPedido}), que esta função não substitui.
 */
public final class RespostaDaIa {

	/** Os motivos em que a IA responde. */
	public static final List<String> MOTIVOS_QUE_RESPONDEM = List.of("ia_primeiro", "humano_primeiro", "fora_do_horario",
			"fora_do_horario_sem_horario");

	/**
	 * Os fatos de um número que decidem se a IA responde agora.
	 *
	 * @param conexao {@code conectado}, {@code conectando} ou {@code desconectado} (a conexão real, calculada no servidor)
	 * @param comServicos a base tem "Serviços e preços"
	 * @param limiteCusto o limite de custo do mês do cliente foi atingido
	 * @param limiteHora o limite de respostas por hora do número foi atingido
	 */
	public record Fatos(boolean ativo, String papel, String conexao, String modo, boolean comServicos, boolean provedorOk,
			boolean dentroDoHorario, boolean semHorario, boolean limiteCusto, boolean limiteHora, int carenciaS) {
	}

	public record Resposta(boolean responde, String motivo, String frase) {
	}

	private RespostaDaIa() {
	}

	/**
	 * Os fatos duradouros bastam para a IA responder (passo "a IA responde" do Início): conectado, modo com IA, Serviços e preços e
	 * provedor. O horário e os limites são passageiros e não entram: a IA volta sozinha.
	 */
	public static boolean fatosDuradouros(Fatos f) {
		return decidir(new Fatos(f.ativo(), f.papel(), f.conexao(), f.modo(), f.comServicos(), f.provedorOk(), false, false, false, false,
				f.carenciaS())).responde();
	}

	public static Resposta decidir(Fatos f) {
		String motivo = motivo(f);
		return new Resposta(MOTIVOS_QUE_RESPONDEM.contains(motivo), motivo, frase(motivo, f.carenciaS()));
	}

	/** O primeiro motivo que vale, na ordem da spec. */
	public static String motivo(Fatos f) {
		if (!f.ativo()) {
			return "inativo";
		}
		if ("comandos".equals(f.papel())) {
			return "comandos";
		}
		if (!"conectado".equals(f.conexao())) {
			return "desconectado";
		}
		if ("desligado".equals(f.modo())) {
			return "desligado";
		}
		if ("sombra".equals(f.modo())) {
			return "sombra";
		}
		if (!f.comServicos()) {
			return "sem_servicos";
		}
		if (!f.provedorOk()) {
			return "sem_provedor";
		}
		String modo = f.modo();
		String positivo;
		if ("ia_primeiro".equals(modo)) {
			positivo = "ia_primeiro";
		}
		else if ("humano_primeiro".equals(modo)) {
			positivo = "humano_primeiro";
		}
		else if (f.semHorario()) {
			positivo = "fora_do_horario_sem_horario";
		}
		else if (f.dentroDoHorario()) {
			return "dentro_do_horario";
		}
		else {
			positivo = "fora_do_horario";
		}
		if (f.limiteCusto()) {
			return "limite";
		}
		return f.limiteHora() ? "limite_hora" : positivo;
	}

	/** A frase da tela. A mesma para a mesma conta em todas as telas. */
	public static String frase(String motivo, int carenciaS) {
		return switch (motivo) {
			case "inativo" -> "Não: o número está desativado";
			case "comandos" -> "Não: é o número de comandos";
			case "desconectado" -> "Não: o número está desconectado";
			case "desligado" -> "Não: modo Desligado";
			case "sombra" -> "Não: modo acompanhado, a IA só sugere";
			case "sem_servicos" -> "Não: faltam os Serviços e preços";
			case "sem_provedor" -> "Não: a IA não está configurada no servidor";
			case "dentro_do_horario" -> "Não agora: dentro do horário comercial";
			case "limite" -> "Não: o limite de uso da IA foi atingido";
			case "limite_hora" -> "Não: o limite de respostas por hora foi atingido";
			case "ia_primeiro" -> "Sim: IA primeiro";
			case "humano_primeiro" -> "Sim, se o colaborador não responder em " + carencia(carenciaS);
			case "fora_do_horario" -> "Sim: fora do horário comercial";
			case "fora_do_horario_sem_horario" -> "Sim, a qualquer hora: não há horário cadastrado";
			default -> motivo;
		};
	}

	/** A frase para o cliente: o provedor do servidor não é assunto dele. */
	public static String fraseDoCliente(String motivo, int carenciaS) {
		return "sem_provedor".equals(motivo) ? "A IA está indisponível agora; fale com a gente" : frase(motivo, carenciaS);
	}

	private static String carencia(int segundos) {
		return segundos >= 60 && segundos % 60 == 0 ? segundos / 60 + " min" : segundos + " s";
	}
}
