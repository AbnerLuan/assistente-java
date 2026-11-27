package br.com.confirmia.assistente.atendimento.relatorios;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import br.com.confirmia.assistente.base.cliente.PercursoDosClientes;
import br.com.confirmia.assistente.base.teste.ForaDoContexto;

import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * CAR.9 a CAR.12 (spec R, R2): os marcos do teste emitidos sozinhos às 07:00 da manhã seguinte ao último dia, sem duplicar (nem com duas voltas ao mesmo tempo), atrasados com
 * o período do marco, só para cliente ativo com início do teste, com a falha de um cliente isolada, e sem nada de WhatsApp nem de e-mail.
 */
@ExtendWith(OutputCaptureExtension.class)
class MarcosDoRelatorioTest extends BaseDosRelatorios {

	@Autowired
	private MarcosDoRelatorio marcos;

	private PercursoDosClientes.Resultado volta() {
		return ForaDoContexto.chamar(marcos::volta);
	}

	@Test
	void car9_o_d3_sai_as_07_00_do_dia_seguinte_com_o_periodo_do_marco_e_nao_duplica() {
		aprovadoEm(2, "2026-11-29 10:00:00-03");
		relogio.definir(LocalDateTime.of(2026, 12, 2, 6, 59, 0));
		volta();
		assertThat(quantos(2, "teste_d3")).isZero();

		relogio.definir(LocalDateTime.of(2026, 12, 2, 7, 0, 0));
		var resultado = volta();
		assertThat(resultado.falhas()).isZero();
		assertThat(quantos(2, "teste_d3")).isEqualTo(1);
		assertThat(campo(2, "teste_d3", "desde")).isEqualTo("2026-11-29");
		assertThat(campo(2, "teste_d3", "ate")).isEqualTo("2026-12-01");
		assertThat(campo(2, "teste_d3", "emitido_por")).isEqualTo("sistema");
		assertThat(campo(2, "teste_d3", "conteudo->>'abertura'")).isNotBlank();

		volta();
		assertThat(quantos(2, "teste_d3")).as("a volta seguinte não duplica").isEqualTo(1);
		assertThat(quantos(2, "teste_d10") + quantos(2, "teste_d20")).isZero();
	}

	@Test
	void car9_duas_voltas_ao_mesmo_tempo_emitem_o_marco_uma_vez_so() throws Exception {
		aprovadoEm(2, "2026-11-29 10:00:00-03");
		relogio.definir(LocalDateTime.of(2026, 12, 9, 7, 0, 0));
		var largada = new CountDownLatch(1);
		var falhas = new AtomicInteger();
		var threads = new Thread[2];
		for (int i = 0; i < threads.length; i++) {
			threads[i] = new Thread(() -> {
				try {
					largada.await();
					falhas.addAndGet(marcos.volta().falhas());
				}
				catch (InterruptedException interrompida) {
					Thread.currentThread().interrupt();
				}
			});
			threads[i].start();
		}
		largada.countDown();
		for (Thread t : threads) {
			t.join();
		}
		assertThat(falhas.get()).isZero();
		assertThat(quantos(2, "teste_d3")).isEqualTo(1);
		assertThat(quantos(2, "teste_d10")).isEqualTo(1);
	}

	@Test
	void car10_d10_e_d20_cobrem_o_acumulado_e_o_servidor_parado_emite_os_atrasados_com_o_periodo_deles() {
		aprovadoEm(2, "2026-11-29 10:00:00-03");
		// parado no dia 3, de volta em 12/12: o d3 e o d10 saem na primeira volta, o d20 só em 19/12
		relogio.definir(LocalDateTime.of(2026, 12, 12, 10, 0, 0));
		volta();
		assertThat(campo(2, "teste_d3", "desde") + " a " + campo(2, "teste_d3", "ate")).isEqualTo("2026-11-29 a 2026-12-01");
		assertThat(campo(2, "teste_d10", "desde") + " a " + campo(2, "teste_d10", "ate")).isEqualTo("2026-11-29 a 2026-12-08");
		assertThat(quantos(2, "teste_d20")).isZero();

		relogio.definir(LocalDateTime.of(2026, 12, 19, 7, 0, 0));
		volta();
		assertThat(campo(2, "teste_d20", "desde") + " a " + campo(2, "teste_d20", "ate")).isEqualTo("2026-11-29 a 2026-12-18");
	}

	@Test
	void car11_cliente_suspenso_ou_sem_inicio_do_teste_nao_recebe_marco() {
		criarCliente(3, "Clinica Suspensa", "suspenso");
		criarCliente(4, "Clinica Sem Inicio", "ativo");
		aprovadoEm(2, "2026-11-29 10:00:00-03");
		aprovadoEm(3, "2026-11-29 10:00:00-03");
		relogio.definir(LocalDateTime.of(2026, 12, 12, 10, 0, 0));
		volta();
		assertThat(quantos(2, "teste_d3")).isEqualTo(1);
		assertThat(quantos(3, "teste_d3")).as("suspenso").isZero();
		assertThat(quantos(4, "teste_d3")).as("sem início do teste").isZero();
	}

	@Test
	void car11_a_falha_de_um_cliente_nao_impede_o_outro_e_o_log_nao_leva_os_numeros(CapturedOutput saida) {
		criarCliente(3, "Clinica C", "ativo");
		aprovadoEm(2, "2026-11-29 10:00:00-03");
		aprovadoEm(3, "2026-11-29 10:00:00-03");
		relogio.definir(LocalDateTime.of(2026, 12, 12, 10, 0, 0));
		comoSuperusuarioExecutar(
				"CREATE FUNCTION falha_sintetica_do_relatorio() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN RAISE EXCEPTION 'falha sintetica Detail Key (x)=(valor-sentinela)'; END $$",
				"CREATE TRIGGER falha_sintetica BEFORE INSERT ON relatorio_emitido FOR EACH ROW WHEN (NEW.tenant_id = 2) EXECUTE FUNCTION falha_sintetica_do_relatorio()");
		try {
			var resultado = volta();
			assertThat(resultado.falhas()).isEqualTo(1);
			assertThat(quantos(2, "teste_d3")).isZero();
			assertThat(quantos(3, "teste_d3")).as("o outro cliente segue").isEqualTo(1);
			assertThat(saida.getAll()).contains("Tarefa relatórios: falha no cliente 2").doesNotContain("valor-sentinela").doesNotContain("atendidas");
		}
		finally {
			comoSuperusuarioExecutar("DROP TRIGGER falha_sintetica ON relatorio_emitido", "DROP FUNCTION falha_sintetica_do_relatorio()");
		}
		volta();
		assertThat(quantos(2, "teste_d3")).as("tenta de novo na volta seguinte").isEqualTo(1);
	}

	@Test
	void car12_a_tarefa_nao_chama_o_whatsapp_nem_o_e_mail() {
		var classes = new ClassFileImporter().withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
				.importPackages("br.com.confirmia.assistente.atendimento.relatorios");
		noClasses().should().dependOnClassesThat().resideInAnyPackage("br.com.confirmia.assistente.canal..", "br.com.confirmia.assistente.webhook..",
				"br.com.confirmia.assistente.base.whatsapp..", "org.springframework.mail..", "jakarta.mail..").check(classes);
		noClasses().should().dependOnClassesThat().haveSimpleNameContaining("EnvioNaConversa").check(classes);
	}
}
