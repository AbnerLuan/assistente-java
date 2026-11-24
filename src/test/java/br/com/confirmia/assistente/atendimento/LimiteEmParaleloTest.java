package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * CA12.33: com max_respostas_hora=3 e 4 conversas do MESMO número respondendo 1 mensagem cada, ao mesmo tempo (as 4 threads dentro do
 * provedor ao mesmo tempo, soltas juntas), saem 3; a quarta é transferida por limite_hora; a reserva é solta no fim, também em descarte
 * e erro (agendador.py:362-384, _Reserva).
 */
@Timeout(240)
class LimiteEmParaleloTest extends BaseDoAgendador {

	@Autowired
	ReservasDaHora reservas;

	private List<String> quatroJids() {
		return List.of(CLI, CLI2, CLI3, "5542999990004" + SUFIXO);
	}

	private List<Thread> quatroEmParalelo() {
		ligar("ia_primeiro", "max_respostas_hora", 3);
		for (String j : quatroJids()) {
			clienteEm("atend-a", numA, j, "oi");
		}
		vencer();
		empresa.responder("responder", Map.of("mensagens", List.of("uma")));
		empresa.pendurar();
		var tarefas = agendador.ciclo();
		assertThat(tarefas).hasSize(4);
		assertThat(empresa.aguardarEntradas(4)).isTrue();
		empresa.liberar();
		esperar(tarefas);
		return tarefas;
	}

	// port: test_spec06_ia_respondendo.py::test_limite_por_hora_reconferido_no_envio
	@Test
	void ca12_33_saem_3_a_quarta_e_transferida_por_limite_hora_e_a_reserva_e_solta() {
		quatroEmParalelo();
		assertThat(envios()).hasSize(3);
		var humanos = quatroJids().stream().filter(j -> "humano".equals(estadoDe(numA, j))).toList();
		assertThat(humanos).hasSize(1);
		long c = conversaId(numA, humanos.getFirst());
		assertThat(eventos(c).getLast().get("dados_json")).isEqualTo("{\"motivo\": \"limite_hora\"}");
		assertThat(pedidosDe(c).getFirst().get("descartada_motivo")).isEqualTo("limite_hora");
		assertThat(num(pedidosDe(c).getFirst().get("enviadas"))).isZero();
		assertThat(reservas.reservadas(numA)).isZero();
		assertThat(estadoDoAgendador.ocupadas()).isZero();
		assertThat(mensagensDe(numA, humanos.getFirst()).stream().filter(m -> "assistant".equals(m.get("papel")))).isEmpty();
	}

	@Test
	void ca12_33_a_reserva_e_solta_no_erro_de_envio() {
		evo.falhar("sendtext", "500");
		quatroEmParalelo();
		assertThat(reservas.reservadas(numA)).isZero();
		assertThat(pedidos().stream().allMatch(p -> "erro_envio".equals(p.get("descartada_motivo")) || "limite_hora".equals(p.get("descartada_motivo"))))
				.isTrue();
	}

	@Test
	void ca12_33_a_reserva_e_solta_no_descarte_por_humano() {
		ligar("ia_primeiro", "max_respostas_hora", 3);
		cliente("oi");
		vencer();
		empresa.pendurar();
		var t = agendador.ciclo();
		assertThat(empresa.aguardarEntradas(1)).isTrue();
		postar("atend-a", msg(CLI).deMim().texto("eu").push("Atendente Zé"));
		esperarMensagens(numA, CLI, 2);
		empresa.liberar();
		esperar(t);
		assertThat(pedidoUnico().get("descartada_motivo")).isEqualTo("humano_assumiu");
		assertThat(reservas.reservadas(numA)).isZero();
	}

	// port: test_spec06_ia_respondendo.py::test_ca06_8_limite_por_hora (a reserva soma à contagem gravada)
	@Test
	void ca12_33_a_reserva_entra_na_contagem_do_limite_enquanto_o_post_esta_em_curso() {
		ligar("ia_primeiro", "max_respostas_hora", 1);
		cliente("oi");
		clienteEm("atend-a", numA, CLI2, "oi");
		vencer();
		var dentro = new AtomicInteger(-1);
		evo.antesDeResponderSendText((pedido, id) -> dentro.set(reservas.reservadas(numA)));
		var tarefas = new ArrayList<Thread>(agendador.ciclo());
		esperar(tarefas);
		assertThat(dentro.get()).isGreaterThanOrEqualTo(1);
		assertThat(envios()).hasSize(1);
		assertThat(reservas.reservadas(numA)).isZero();
	}
}
