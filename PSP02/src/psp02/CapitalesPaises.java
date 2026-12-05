package psp02;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Semaphore;

/**
 * @author Ismael Sánchez Sánchez
 */



public class CapitalesPaises {

    private static final Path FICHERO = Paths.get("paises.txt");

    /*
     * Clase encargada de controlar el acceso concurrente
     * al fichero mediante semáforos.
     */
    static class GestorFichero {

        //Semáforos para el control de acceso de lectores y escritores
        private final Semaphore controlLectoresActivos =
                new Semaphore(1, true);
        
        //Impide que accedan lectores y escritores a la vez
        private final Semaphore accesoFichero =
                new Semaphore(1, true);

        //Limita los lectores simultáneos a 4.
        private final Semaphore limiteLectores =
                new Semaphore(4, true);

        //Evita que nuevos lectores adelanten a los escritores.
        private final Semaphore escritorEsperando =
                new Semaphore(1, true);

        private int lectoresActivos = 0;

        /*
         * Cuenta las actualizaciones del fichero.
         * Protege la versión y la lista de lectores bloqueados.
         */
        private final Semaphore controlEstado =
                new Semaphore(1, true);

        private long version = 0;

        //Cada lector bloqueado tiene su propio semáforo.
        private final List<Semaphore> lectoresEsperando =
                new ArrayList<>();


        /*
         * Entrada de un lector
         *
         * Se permite que entren hasta cuatro lectores.
         * Si es el primer lector, adquiere el acceso al fichero.
         */
        private void entrarComoLector() {

            limiteLectores.acquireUninterruptibly();

            //El lector pasa por el escritorEsperando.
            escritorEsperando.acquireUninterruptibly();
            escritorEsperando.release();

            controlLectoresActivos.acquireUninterruptibly();

            try {
                if (lectoresActivos == 0) {
                    accesoFichero.acquireUninterruptibly();
                }

                lectoresActivos++;

            } finally {
                controlLectoresActivos.release();
            }
        }


        /*
         * Salida de un lector
         *
         * El último lector libera el acceso al fichero
         * para que pueda entrar un escritor.
         */
        private void salirComoLector() {

            controlLectoresActivos.acquireUninterruptibly();

            try {
                lectoresActivos--;

                if (lectoresActivos == 0) {
                    accesoFichero.release();
                }

            } finally {
                controlLectoresActivos.release();
                limiteLectores.release();
            }
        }


        /*
         * Devuelve la versión actual del fichero.
         */
        private long obtenerVersion() {

            controlEstado.acquireUninterruptibly();

            try {
                return version;
            } finally {
                controlEstado.release();
            }
        }


        /*
         * Registra un lector que no ha encontrado el país.
         *
         * Si la versión ha cambiado desde que comenzó
         * su búsqueda, no necesita esperar.
         *
         * Si no ha cambiado, queda registrado para recibir
         * una notificación del siguiente escritor.
         */
        private Semaphore registrarEspera(long versionLeida) {

            controlEstado.acquireUninterruptibly();

            try {

                if (version != versionLeida) {
                    return null;
                }

                Semaphore semaforoPersonal =
                        new Semaphore(0, true);

                lectoresEsperando.add(semaforoPersonal);

                return semaforoPersonal;

            } finally {
                controlEstado.release();
            }
        }


        /*
         * Busca secuencialmente un país en el fichero.
         */
        private String buscarEnFichero(String pais)
                throws IOException {

            try (BufferedReader br = Files.newBufferedReader(
                    FICHERO, StandardCharsets.UTF_8)) {

                String linea;

                while ((linea = br.readLine()) != null) {

                    int separador = linea.indexOf(':');

                    if (separador == -1) {
                        continue;
                    }

                    String paisFichero =
                            linea.substring(0, separador).trim();

                    String capitalFichero =
                            linea.substring(separador + 1).trim();

                    if (paisFichero.equalsIgnoreCase(pais)) {
                        return capitalFichero;
                    }
                }
            }

            return null;
        }


        /*
         * Consulta de un lector
         *
         * Si no encuentra el país, espera a que un escritor
         * modifique el fichero y vuelve a realizar la búsqueda.
         */
        public void consultar(String pais,
                              Semaphore avisoLectorInglaterra)
                throws IOException {

            boolean yaAvisado = false;

            while (true) {

                //Se obtiene la versión antes de consultar.
                long versionLeida = obtenerVersion();

                String capital;

                //Entrada a la zona de lectura.
                entrarComoLector();

                try {
                    capital = buscarEnFichero(pais);
                } finally {
                    salirComoLector();
                }

                //Termina si encuentra el país.
                if (capital != null) {

                    System.out.println(
                            "La capital de " + pais + " es " + capital
                    );

                    return;
                }

                /*
                 * Si no se ha encontrado el país.
                 *
                 * Se comprueba que ningún escritor haya actualizado
                 * el fichero desde que comenzó la búsqueda.
                 */
                Semaphore semaforoPersonal =
                        registrarEspera(versionLeida);

                if (semaforoPersonal == null) {

                    //Hay una actualización durante la búsqueda.
                    //Se vuelve a consultar sin quedarse bloqueado.
                    continue;
                }

                System.out.println(
                        "No se ha encontrado la capital del país "
                        + pais
                        + ", esperando a la actualización de un escritor"
                );

                /*
                 * Este aviso se utiliza para organizar
                 * la prueba: el escritor de Inglaterra no empezará
                 * hasta que este lector esté realmente esperando.
                 */
                if (!yaAvisado
                        && avisoLectorInglaterra != null
                        && pais.equalsIgnoreCase("Inglaterra")) {

                    avisoLectorInglaterra.release();
                    yaAvisado = true;
                }

                //El lector queda bloqueado hasta que haya una actualización.
                semaforoPersonal.acquireUninterruptibly();

                //Al despertarse, el bucle realiza otra búsqueda.
            }
        }


        /*
         * Notificación de una actualización
         *
         * Se incrementa la versión y se despiertan 
         * los lectores que estaban esperando.
         */
        private void notificarActualizacion() {

            List<Semaphore> notificaciones;

            controlEstado.acquireUninterruptibly();

            try {

                version++;

                notificaciones =
                        new ArrayList<>(lectoresEsperando);

                lectoresEsperando.clear();

            } finally {
                controlEstado.release();
            }

            //Cada lector recibe una notificación individual.
            for (Semaphore semaforo : notificaciones) {
                semaforo.release();
            }
        }


        /*
         * Escritura en el fichero
         *
         * Solo un escritor puede acceder al fichero.
         * Antes de insertar, comprueba que el país no exista.
         */
        public void insertar(String pais, String capital)
                throws IOException {

            //El escritor cierra el paso a nuevos lectores.
            escritorEsperando.acquireUninterruptibly();

            //Acceso exclusivo al fichero.
            accesoFichero.acquireUninterruptibly();

            try {

                String capitalExistente =
                        buscarEnFichero(pais);

                if (capitalExistente != null) {

                    System.out.println(
                            "El país " + pais
                            + " ya existe en la Base de Datos"
                    );

                    return;
                }

                //Añade la nueva pareja de país y capital.
                try (BufferedWriter bw = Files.newBufferedWriter(
                        FICHERO,
                        StandardCharsets.UTF_8,
                        java.nio.file.StandardOpenOption.APPEND)) {

                    bw.write(pais + ":" + capital);
                    bw.newLine();
                }

                System.out.println(
                        "Se ha añadido la capital " + capital
                        + " del país " + pais
                        + " correctamente a la Base de Datos"
                );

                //Despierta a los lectores bloqueados.
                notificarActualizacion();

            } finally {

                //Libera la exclusividad de acceso.
                accesoFichero.release();
                escritorEsperando.release();
            }
        }
    }


    /*
     * HILO LECTOR
     */
    static class Lector implements Runnable {

        private final String pais;
        private final GestorFichero gestor;
        private final Semaphore avisoInglaterra;
        private final Semaphore terminados;

        public Lector(String pais,
                      GestorFichero gestor,
                      Semaphore avisoInglaterra,
                      Semaphore terminados) {

            this.pais = pais;
            this.gestor = gestor;
            this.avisoInglaterra = avisoInglaterra;
            this.terminados = terminados;
        }

        @Override
        public void run() {

            try {
                gestor.consultar(pais, avisoInglaterra);

            } catch (IOException e) {

                System.err.println(
                        "Error al leer el fichero: " + e.getMessage()
                );

            } finally {
                terminados.release();
            }
        }
    }


    /*
     * Hilo escritor
     */
    static class Escritor implements Runnable {

        private final String pais;
        private final String capital;
        private final GestorFichero gestor;

        //Semáforo opcional para coordinar la prueba.
        private final Semaphore esperarLector;
        private final Semaphore terminados;

        public Escritor(String pais,
                        String capital,
                        GestorFichero gestor,
                        Semaphore esperarLector,
                        Semaphore terminados) {

            this.pais = pais;
            this.capital = capital;
            this.gestor = gestor;
            this.esperarLector = esperarLector;
            this.terminados = terminados;
        }

        @Override
        public void run() {

            try {

                /*
                 * Solo se utiliza en la prueba para garantizar
                 * que Inglaterra se añada cuando su lector
                 * ya está bloqueado.
                 */
                if (esperarLector != null) {
                    esperarLector.acquireUninterruptibly();
                }

                gestor.insertar(pais, capital);

            } catch (IOException e) {

                System.err.println(
                        "Error al escribir en el fichero: "
                        + e.getMessage()
                );

            } finally {
                terminados.release();
            }
        }
    }


    /*
     * Método main
     */
    public static void main(String[] args) throws IOException {

        //Creamos el fichero inicial.
        Files.write(
                FICHERO,
                Arrays.asList(
                        "Austria:Viena",
                        "Francia:Paris",
                        "Japon:Tokio",
                        "Alemania:Berlin",
                        "Portugal:Lisboa",
                        "Italia:Roma"
                ),
                StandardCharsets.UTF_8
        );

        GestorFichero gestor = new GestorFichero();

        /*
         * Semáforo de coordinación para garantizar que
         * el escritor de Inglaterra espere al lector bloqueado.
         */
        Semaphore lectorInglaterraEsperando =
                new Semaphore(0, true);

        /*
         * Semáforo para que el hilo principal espere
         * a que terminen los 4 lectores y los 3 escritores.
         */
        Semaphore terminados = new Semaphore(0);


        //Creamos los cuatro lectores.
        Thread lector1 = new Thread(
                new Lector("Austria", gestor, null, terminados)
        );

        Thread lector2 = new Thread(
                new Lector("Francia", gestor, null, terminados)
        );

        Thread lector3 = new Thread(
                new Lector("Italia", gestor, null, terminados)
        );

        Thread lector4 = new Thread(
                new Lector(
                        "Inglaterra",
                        gestor,
                        lectorInglaterraEsperando,
                        terminados
                )
        );


        //Creamos los tres escritores.
        Thread escritor1 = new Thread(
                new Escritor(
                        "Noruega",
                        "Oslo",
                        gestor,
                        null,
                        terminados
                )
        );

        //Intenta insertar Francia, que ya existe.
        Thread escritor2 = new Thread(
                new Escritor(
                        "Francia",
                        "Paris",
                        gestor,
                        null,
                        terminados
                )
        );

        //Esperará a que el lector de Inglaterra esté bloqueado.
        Thread escritor3 = new Thread(
                new Escritor(
                        "Inglaterra",
                        "Londres",
                        gestor,
                        lectorInglaterraEsperando,
                        terminados
                )
        );


        //Lanzamos los cuatro lectores.
        lector1.start();
        lector2.start();
        lector3.start();
        lector4.start();

        //Lanzamos los tres escritores.
        escritor1.start();
        escritor2.start();
        escritor3.start();


        //Esperamos a que terminen los siete hilos.
        for (int i = 0; i < 7; i++) {
            terminados.acquireUninterruptibly();
        }

        System.out.println("Todos los hilos han terminado.");
    }
}
