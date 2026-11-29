package br.com.confirmia.assistente.base.avisos;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.ForaDoContexto;

/** Spec J, CAJ.8 e CAJ.14 no caso "sem cota": o e-mail do provedor não cabe mais hoje (limite zero). */
@TestPropertySource(properties = {"assistente.email.limite-diario=0", "assistente.email.reserva-diaria=0"})
class SemCotaTest extends BaseDosAvisos {

	@Autowired
	AvisoDoFimDoTeste aviso;

	@Test
	void caj8_sem_cota_nada_fica_reservado_e_nenhuma_excecao_sobe() {
		clienteComResponsavel(2, "ativo", "ana@exemplo.test");
		aprovadoEm(2, "2026-10-01T10:00:00-03:00");

		var resultado = ForaDoContexto.chamar(aviso::volta);

		assertThat(resultado.falhas()).isZero();
		assertThat(carteiro.enviados()).isEmpty();
		assertThat(avisosGravados(2)).isZero();
	}

	@Test
	void caj14_sem_cota_o_aceite_continua_gravado_com_a_resposta_de_sempre() throws Exception {
		clienteComResponsavel(2, "ativo", "ana@exemplo.test");
		var r = enviar("POST", "/api/conta/aceites", tokenDoUsuarioNoCliente(200),
				json("documentos", List.of(Map.of("documento", "termo-do-teste", "versao", "2"))));
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		assertThat(corpo(r).get("ok").asBoolean()).isTrue();
		assertThat(escalarNoCliente(2, Long.class, "SELECT count(*) FROM aceite")).isEqualTo(1);
		Thread.sleep(700);
		assertThat(carteiro.enviados().stream().filter(e -> e.chaveDeIdempotencia().startsWith("aceite:"))).isEmpty();
	}
}
