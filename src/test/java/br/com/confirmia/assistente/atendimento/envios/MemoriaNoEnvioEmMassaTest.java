package br.com.confirmia.assistente.atendimento.envios;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.atendimento.memoria.MemoriaDoContato;

/**
 * Spec M, M3 (CAM3.2) com a chave ligada: o envio em massa troca só {@code {nome}} (nome preferido, depois o primeiro nome do WhatsApp), pula o item cujo texto era só o nome e
 * não há nome, e o lote com outra variável de memória é recusado (422 {@code texto_invalido}) antes de gravar. A Evolution é a falsa do loopback.
 */
@TestPropertySource(properties = "assistente.memoria-do-contato.ativo=true")
@Timeout(300)
class MemoriaNoEnvioEmMassaTest extends BaseDoEnvioEmMassa {

	@Autowired
	private MemoriaDoContato memoria;

	@Test
	void cam3_2_o_envio_real_troca_o_nome_preferido_o_do_whatsapp_e_tira_o_que_nao_tem() {
		long c1 = semearConversa(numA, jidDe(tel(1)), "Maria Souza", "ia");
		semearConversa(numA, jidDe(tel(2)), "Joana Lima", "ia");
		memoria.definirLembrar(numA, true);
		memoria.editarContato(c1, "Aninha", "Cliente antiga.", "Veio em outubro.");
		long lote = novoLote("texto", "Oi, {nome}! Temos horário.", "numeros", tels(1, 3));
		for (int i = 0; i < 6; i++) {
			em(300);
		}
		assertThat(estados(lote)).containsOnly("enviado");
		assertThat(textosEnviados()).containsExactlyInAnyOrder("Oi, Aninha! Temos horário.", "Oi, Joana! Temos horário.", "Oi! Temos horário.");
		assertThat(String.join("|", textosEnviados())).doesNotContain("antiga").doesNotContain("outubro").doesNotContain("{");
	}

	@Test
	void cam3_2_texto_so_com_o_nome_e_contato_sem_nome_e_pulado_com_motivo() {
		semearConversa(numA, jidDe(tel(1)), "Maria", "ia");
		long lote = novoLote("texto", "{nome}", "numeros", tels(1, 2));
		for (int i = 0; i < 6; i++) {
			em(300);
		}
		assertThat(textosEnviados()).containsExactly("Maria");
		assertThat(itens(lote).stream().map(i -> i.get("motivo")).toList()).containsExactly(null, "sem_nome");
	}

	@Test
	void cam3_2_o_lote_com_outra_variavel_de_memoria_e_recusado_antes_de_gravar() {
		for (String v : List.of("{interesse}", "{fatos}", "{resumo}", "{Sobre}", "{ historico }")) {
			var r = criar("texto", "Oi {nome}, " + v);
			assertThat(r.status()).as(v).isEqualTo(422);
			assertThat(r.corpo()).contains("texto_invalido");
		}
		assertThat(quantosLotes()).isZero();
		assertThat(criar("texto", "Oi {nome}, {promocao}").status()).as("variável que não é de memória segue como texto").isEqualTo(201);
	}
}
