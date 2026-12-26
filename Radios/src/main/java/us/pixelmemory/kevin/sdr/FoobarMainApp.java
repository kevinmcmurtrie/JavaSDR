package us.pixelmemory.kevin.sdr;

//import java.io.ByteArrayInputStream;
//import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
//import java.io.InputStream;

//import javax.sound.sampled.AudioFileFormat.Type;
import javax.sound.sampled.AudioFormat;
//import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.SourceDataLine;
import javax.sound.sampled.UnsupportedAudioFileException;

import us.pixelmemory.kevin.sdr.receivers.FMBroadcast;
import us.pixelmemory.kevin.sdr.sampleformat.SampleConverters;
import us.pixelmemory.kevin.sdr.sampleformat.SampleConverters.SampleReader;

public class FoobarMainApp {

	public static void main(String[] args) throws InterruptedException, UnsupportedAudioFileException, IOException, LineUnavailableException {
		final float IQGain = 30f;
		final String music= "/home/mcmurtri/SDR/SDRconnect_IQ_20250211_155243_98500000HZ.wav"; //Trash pilot
		final String talk= "/home/mcmurtri/SDR/SDRconnect_IQ_20250214_122829_105700000HZ.wav"; //Super clean.  PI=0x499B
		final String bbc= "/home/mcmurtri/SDR/SDRconnect_IQ_20250222_223902_88500000HZ.wav";//Pilot phase jumps
		final String wild= "/home/mcmurtri/SDR/SDRconnect_IQ_20250222_221653_94900000HZ.wav";
		final String talk2= "/home/mcmurtri/SDR/SDRconnect_IQ_20250222_224030_88500000HZ.wav"; //Pilot phase jumps
		final String needle= "/home/mcmurtri/SDR/SDRconnect_IQ_20250222_232117_97300000HZ.wav"; //fast
		final String highStereo = "/home/mcmurtri/SDR/SDRconnect_IQ_20250222_232434_99700000HZ.wav";
		final String punk = "/home/mcmurtri/SDR/SDRconnect_IQ_20250227_225432_90500000HZ.wav"; //Very weak
		final String rdsTest = "/home/mcmurtri/SDR/SDRuno_20200907_184033Z_88110kHz.wav"; // From SDR, wrong pilot frequency

		
		final float audioSampleRate= 41000f;
		
		
		
		final String theFile= music;
		final float offset= 0f;//0.8f * 1000000;
		
		
//		class BAOS extends ByteArrayOutputStream {
//			InputStream toInput () {
//				return new ByteArrayInputStream(buf, 0, count);
//			}
//		}
//		BAOS audioBuffer= new BAOS();
		
		AudioFormat outputFormat= new AudioFormat(audioSampleRate, 16, 2, true, false); 
		
		try (SampleReader<IOException> sr = SampleConverters.createPcmSigned16BitLeReader(AudioSystem.getAudioInputStream(new File(theFile)), IQGain);
				SourceDataLine line= AudioSystem.getSourceDataLine(outputFormat)) {
			
			line.open();
			line.start();

			final float rawSampleRate= sr.getSampleRateHz();		
			final FloatPairConsumer<RuntimeException> audioOut= SampleConverters.createPcmSignedStereo16BitLe(line::write);
			final FMBroadcast<RuntimeException> fmradio= new FMBroadcast<>(rawSampleRate, offset, 5000f, audioOut, audioSampleRate, FMBroadcast.NorthAmerica, true);
			final IQSample iq = new IQSample();
			while (sr.read(iq)) {
				fmradio.accept(iq);
			}
			
			line.drain();
		}
		
//		AudioInputStream recordingAdaptor= new AudioInputStream(audioBuffer.toInput(), outputFormat, audioBuffer.size());
//		AudioSystem.write(recordingAdaptor, Type.WAVE, new File(theFile + "to.wav"));
	}
}
